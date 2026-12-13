from argparse import ArgumentParser
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import zipfile


REPOSITORY = "sepahna/mbarani-android"
REPOSITORY_ID = "1445495592"
MASTER = "refs/heads/master"
ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
NATIVE_LIBRARIES = {"libgojni.so", "libhev-socks5-tunnel.so", "libhevsockstun.so"}
CURRENT_STABLE = (2, 3, 51)
CURRENT_STABLE_CODE = 4_000_791
SENSITIVE_LITERAL = re.compile(
    rb"(?:gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{40,}|"
    rb"-----BEGIN (?:[A-Z]+ )?PRIVATE KEY-----\r?\n[A-Za-z0-9+/=\r\n]{64,}"
    rb"-----END (?:[A-Z]+ )?PRIVATE KEY-----)"
)


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def verify_context(mode, env):
    ref = env.get("GITHUB_REF")
    workflow = "alpha-build.yml" if mode == "alpha" else "stable-release.yml"
    require(
        env.get("GITHUB_REPOSITORY") == REPOSITORY and env.get("GITHUB_REPOSITORY_ID") == REPOSITORY_ID,
        "Unexpected repository",
    )
    require(env.get("GITHUB_EVENT_NAME") == "workflow_dispatch", "Manual dispatch required")
    require(ref == MASTER, "Dispatch must use the protected default branch")
    require(
        env.get("GITHUB_WORKFLOW_REF") == f"{REPOSITORY}/.github/workflows/{workflow}@{MASTER}",
        "Unexpected workflow definition",
    )
    requested = env.get("REQUESTED_SHA", "")
    require(re.fullmatch(r"[a-f0-9]{40}", requested), "A full lowercase commit SHA is required")
    if mode == "stable":
        require(env.get("STABLE_PREPARATION_READY") == "true", "Stable preparation is disabled")
        require(env.get("GITHUB_RUN_ATTEMPT") == "1", "Stable preparation requires a new dispatch")
        require(requested == env.get("GITHUB_SHA"), "SHA must equal the reviewed dispatch commit")
    return requested


def verify_checkout(mode, source):
    requested = verify_context(mode, os.environ)
    actual = subprocess.check_output(["git", "-C", source, "rev-parse", "HEAD"], text=True).strip()
    require(actual == requested, "Checkout does not match the approved SHA and branch tip")
    if mode == "alpha":
        tracked = subprocess.check_output(["git", "-C", source, "ls-files", "-z"]).decode("utf-8").split("\0")
        for name in filter(None, tracked):
            path = Path(source) / name
            require(path.name.lower() != ".env" and path.suffix.lower() not in {".jks", ".keystore", ".p12", ".pfx"},
                    "Signing or environment file in Alpha source")
            require(not path.is_symlink(), "Symlink in Alpha source")
            if path.is_file() and path.suffix.lower() != ".aar":
                require(not SENSITIVE_LITERAL.search(path.read_bytes()), "Sensitive literal in Alpha source")
    return actual


def read_badging(apk):
    executable = "aapt.exe" if os.name == "nt" else "aapt"
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0"
    badging = subprocess.check_output([tools / executable, "dump", "badging", apk], text=True, encoding="utf-8")
    fields = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", badging, re.M)
    require(fields, "APK package or version is unreadable")
    return fields.group(1), fields.group(2), fields.group(3), badging


def verify_apk(mode, apk, output):
    package, code, version, badging = read_badging(apk)
    with zipfile.ZipFile(apk) as archive:
        require(archive.testzip() is None, "APK integrity check failed")
        names = set(archive.namelist())
        require(
            {part.split("/")[1] for part in names if re.fullmatch(r"lib/[^/]+/[^/]+\.so", part)} == ABIS,
            "APK does not contain exactly the expected four ABIs",
        )
        for abi in ABIS:
            for library in NATIVE_LIBRARIES:
                entry = f"lib/{abi}/{library}"
                require(entry in names, f"Missing required native library for {abi}")
                with archive.open(entry) as library_file:
                    require(library_file.read(4) == b"\x7fELF", f"Invalid native library for {abi}")
        if mode == "alpha":
            for entry in names:
                require(not SENSITIVE_LITERAL.search(archive.read(entry)), "Sensitive literal in Alpha APK")
        if mode == "stable":
            require(
                not any(re.fullmatch(r"META-INF/(?:[^/]+\.(?:RSA|DSA|EC|SF)|SIG-[^/]+)", n, re.I) for n in names),
                "Stable candidate must be unsigned",
            )
            with apk.open("rb") as binary:
                binary.seek(archive.start_dir - 16)
                require(binary.read(16) != b"APK Sig Block 42", "Stable candidate contains an APK signature")

    with apk.open("rb") as binary:
        digest = hashlib.file_digest(binary, "sha256").hexdigest()
    if mode == "stable":
        require(package == "ir.mbarani.client" and "application-debuggable" not in badging, "Unexpected Stable identity")
        require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version), "Stable version must be numeric")
        require(tuple(map(int, version.split("."))) > CURRENT_STABLE, "Version must exceed the preserved Stable release")
        require(int(code) > CURRENT_STABLE_CODE, "Version code must exceed the preserved Stable release")
        with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as handle:
            handle.write(f"digest={digest}\nversion={version}\nversion_code={code}\n")
        return

    require(package == "ir.mbarani.client.alpha3" and "application-debuggable" in badging, "Unexpected Alpha identity")
    require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+-alpha3(?:[.-][0-9]+)?", version), "Unexpected Alpha version")
    sdk_tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0"
    signer = sdk_tools / ("apksigner.bat" if os.name == "nt" else "apksigner")
    signature = subprocess.check_output([signer, "verify", "--print-certs", apk], text=True)
    require("CN=Android Debug" in signature, "APK lacks an Android debug signing certificate")
    signed = re.search(r"certificate SHA-256 digest: ([a-f0-9]{64})", signature)
    require(signed, "APK signing certificate digest is missing")
    signing_store = Path(os.environ["ANDROID_USER_HOME"]) / "debug.keystore"
    keytool = Path(os.environ["JAVA_HOME"]) / "bin" / ("keytool.exe" if os.name == "nt" else "keytool")
    certificate = subprocess.check_output([
        keytool, "-exportcert", "-keystore", signing_store, "-alias", "androiddebugkey", "-storepass", "android",
    ])
    require(signed.group(1) == hashlib.sha256(certificate).hexdigest(), "APK signature does not match this run's test key")
    commit = verify_context(mode, os.environ)
    output.mkdir(exist_ok=False)
    shutil.copyfile(apk, output / apk.name)
    (output / "manifest.json").write_text(json.dumps({
        "application_id": package,
        "version": version,
        "version_code": code,
        "sha256": digest,
        "test_certificate_sha256": signed.group(1),
        "source_commit": commit,
        "workflow_commit": os.environ["GITHUB_SHA"],
        "run_id": os.environ["GITHUB_RUN_ID"],
    }, indent=2) + "\n", encoding="utf-8")


def main():
    parser = ArgumentParser()
    parser.add_argument("mode", choices=["alpha", "stable"])
    parser.add_argument("operation", choices=["context", "checkout", "apk"])
    parser.add_argument("--source", default=".")
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if args.operation == "context":
        verify_context(args.mode, os.environ)
    elif args.operation == "checkout":
        verify_checkout(args.mode, args.source)
    else:
        verify_apk(args.mode, args.apk, args.output)


if __name__ == "__main__":
    main()
