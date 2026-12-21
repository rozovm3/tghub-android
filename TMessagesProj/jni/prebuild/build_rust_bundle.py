#!/usr/bin/env python3
"""TGHub: the Android Rust bundle (libtgrust.a per ABI) on any host, Windows included.

The same steps as upstream's build_rust_bundle.sh, which runs only on macOS and Linux: every Rust library of
libtmessages in one static archive per ABI with the toolchain pinned in jni/rust-bundle/rust-toolchain.toml,
pre-linked into one object whose only global symbols are the libraries' C APIs, then archived deterministically.
Upstream's script stays as it is; this one exists so the archive can be rebuilt on a Windows PC with rustup and
the Android NDK the Gradle build already uses, without WSL.

    python build_rust_bundle.py                       (all four ABIs)
    python build_rust_bundle.py --abi arm64-v8a       (one ABI)
    python build_rust_bundle.py --lib-dir OUT         (write the archives elsewhere, e.g. to compare)

Needs: rustup with the pinned toolchain and its Android targets; the NDK (ANDROID_NDK_HOME, or sdk.dir from
local.properties plus ndk/<NDK_VERSION>).
"""

import argparse
import os
import platform
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

NDK_VERSION = os.environ.get("NDK_VERSION", "27.2.12479018")
API = os.environ.get("API", "21")
ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64", "x86"]
RUST_TARGET = {
    "arm64-v8a": "aarch64-linux-android",
    "armeabi-v7a": "armv7-linux-androideabi",
    "x86": "i686-linux-android",
    "x86_64": "x86_64-linux-android",
}
CLANG_TRIPLE = {"armeabi-v7a": "armv7a-linux-androideabi"}
# The C APIs that stay global in the pre-linked object; everything else (std, the allocator, compiler-builtins)
# stays local to it. Upstream's list plus tgsync_* (TGHub Sync core).
KEEP_GLOBAL = ["tlottie_*", "tinyasr_*", "tinylid_*", "mt_*", "twc_*", "uniffi_*", "UNIFFI_*", "ffi_wallet_*",
               "ffi_gram_*", "tgsync_*"]

SCRIPT_DIR = Path(__file__).resolve().parent


def fail(message):
    print(f"error: {message}", file=sys.stderr)
    sys.exit(1)


def run(args, **kwargs):
    print("+ " + " ".join(str(a) for a in args), flush=True)
    subprocess.run([str(a) for a in args], check=True, **kwargs)


def output(args, **kwargs):
    return subprocess.run([str(a) for a in args], check=True, capture_output=True, text=True, **kwargs).stdout.strip()


def find_ndk(jni_dir):
    home = os.environ.get("ANDROID_NDK_HOME")
    if home:
        return Path(home)
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    if not sdk:
        properties = jni_dir.parent.parent / "local.properties"
        if properties.is_file():
            for line in properties.read_text(encoding="utf-8").splitlines():
                if line.startswith("sdk.dir="):
                    sdk = line[len("sdk.dir="):].replace("\\:", ":").replace("\\\\", "\\")
    if not sdk:
        fail("set ANDROID_NDK_HOME or ANDROID_SDK_ROOT (or sdk.dir in local.properties)")
    return Path(sdk) / "ndk" / NDK_VERSION


def ndk_host_tag():
    system = platform.system()
    if system == "Windows":
        return "windows-x86_64"
    if system == "Linux":
        return "linux-aarch64" if platform.machine() in ("aarch64", "arm64") else "linux-x86_64"
    if system == "Darwin":
        return "darwin-x86_64"
    fail(f"unsupported host: {system}")


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--abi", action="append", choices=ABIS, help="ABI to build (repeatable); default: all four")
    parser.add_argument("--jni-dir", type=Path, default=SCRIPT_DIR.parent, help="TMessagesProj/jni")
    parser.add_argument("--lib-dir", type=Path, help="output root (default: <jni>/prebuild/lib)")
    parser.add_argument("--target-dir", type=Path, help="Cargo target dir (default: <jni>/rust-bundle/target)")
    parser.add_argument("--record-only", action="store_true", help="only rewrite RUST_BUNDLE_COMMITS for the ABIs")
    args = parser.parse_args()

    jni_dir = args.jni_dir.resolve()
    bundle_dir = jni_dir / "rust-bundle"
    lib_dir = (args.lib_dir or jni_dir / "prebuild" / "lib").resolve()
    target_dir = (args.target_dir or bundle_dir / "target").resolve()
    abis = args.abi or ABIS

    if not (bundle_dir / "Cargo.toml").is_file():
        fail(f"{bundle_dir} has no Cargo.toml")
    for tool in ("cargo", "rustup"):
        if not shutil.which(tool):
            fail(f"{tool} is needed (rustup installs both)")

    ndk = find_ndk(jni_dir)
    toolchain = ndk / "toolchains" / "llvm" / "prebuilt" / ndk_host_tag()
    exe = ".exe" if platform.system() == "Windows" else ""
    cmd = ".cmd" if platform.system() == "Windows" else ""
    lld, objcopy, ar, strip, nm = (toolchain / "bin" / f"{name}{exe}" for name in ("ld.lld", "llvm-objcopy", "llvm-ar",
                                                                                       "llvm-strip", "llvm-nm"))
    for tool in (lld, objcopy, ar, strip, nm):
        if not tool.is_file():
            fail(f"{tool} not found (NDK {NDK_VERSION})")

    # rustup resolves the bundle's pinned toolchain in its directory.
    rustc = output(["rustup", "which", "rustc"], cwd=bundle_dir)
    rust_sysroot = output([rustc, "--print", "sysroot"])
    installed = output(["rustup", "target", "list", "--installed"], cwd=bundle_dir).split()
    missing = [RUST_TARGET[abi] for abi in abis if RUST_TARGET[abi] not in installed]
    if missing:
        fail("Rust Android targets are not installed: " + " ".join(missing) + " (rustup target add ...)")
    cargo_home = os.environ.get("CARGO_HOME") or str(Path.home() / ".cargo")

    env = dict(os.environ)
    env.pop("RUSTFLAGS", None)
    env.update(RUSTC=rustc, CARGO_TARGET_DIR=str(target_dir), CARGO_INCREMENTAL="0", SOURCE_DATE_EPOCH="1",
               TZ="UTC", LC_ALL="C")
    print(f"Building the Rust bundle Android archives\n  rustc: {output([rustc, '--version'])}\n"
          f"  NDK: {ndk}\n  target dir: {target_dir}\n  output: {lib_dir}", flush=True)

    if args.record_only:
        record_commits(jni_dir, bundle_dir, rustc, abis)
        return

    for abi in abis:
        rust_target = RUST_TARGET[abi]
        # Virtual paths in the objects, so the archives do not depend on the checkout location or the user account.
        flags = [f"--remap-path-prefix={jni_dir}=/jni", f"--remap-path-prefix={target_dir}=/rust-bundle-target",
                 f"--remap-path-prefix={rust_sysroot}=/rust-sysroot", f"--remap-path-prefix={cargo_home}=/cargo-home",
                 "-Cdebuginfo=0"]
        if os.environ.get("RUST_UNWIND_TABLES", "yes") == "no":
            flags.append("-Cforce-unwind-tables=no")
        if abi == "arm64-v8a":
            flags += ["--cfg", "aes_armv8"]
        if abi == "armeabi-v7a":
            flags.append("-Ctarget-feature=+neon")
        env["CARGO_ENCODED_RUSTFLAGS"] = "\x1f".join(flags)

        # Crates with C or assembly parts (cc-rs) use the NDK's clang for the ABI.
        clang = toolchain / "bin" / f"{CLANG_TRIPLE.get(abi, rust_target)}{API}-clang{cmd}"
        clangxx = toolchain / "bin" / f"{CLANG_TRIPLE.get(abi, rust_target)}{API}-clang++{cmd}"
        target_env = rust_target.replace("-", "_")
        env[f"CC_{target_env}"] = str(clang)
        env[f"CXX_{target_env}"] = str(clangxx)
        env[f"AR_{target_env}"] = str(ar)
        env[f"CARGO_TARGET_{target_env.upper()}_LINKER"] = str(clang)

        print(f"Building {abi} ({rust_target})", flush=True)
        run(["cargo", "build", "--lib", "--locked", "--profile", "release", "--target", rust_target],
            cwd=bundle_dir, env=env)
        artifact = target_dir / rust_target / "release" / "libtgrust.a"
        if not artifact.is_file():
            fail(f"Cargo did not emit {artifact}")

        prelinked = target_dir / rust_target / "release" / "tgrust.o"
        run([lld, "-r", "--whole-archive", artifact, "-o", prelinked])
        run([objcopy, "--wildcard"] + [f"--keep-global-symbol={pattern}" for pattern in KEEP_GLOBAL] + [prelinked])
        if os.environ.get("RUST_UNWIND_TABLES", "yes") == "no":
            run([objcopy, "--remove-section=.eh_frame", "--remove-section=.rela.eh_frame", prelinked])

        destination = lib_dir / abi / "libtgrust.a"
        destination.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=destination.parent) as temporary:
            archive = Path(temporary) / "libtgrust.a"
            run([ar, "rcD", archive, prelinked])
            run([strip, "--strip-debug", archive])
            normalized = Path(temporary) / "normalized.a"
            run([objcopy, "--remove-section=.comment", archive, normalized])
            os.replace(normalized, destination)
        # RUSTSEC-2026-0620: curve25519-dalek's AVX-512 backend (compiled only by a nightly rustc) must never ship.
        symbols = output([nm, destination]).splitlines()
        if any("curve25519_dalek" in line and ("avx512" in line or "ifma" in line) for line in symbols):
            destination.unlink()
            fail(f"{abi}: curve25519-dalek's AVX-512 backend is in the archive (RUSTSEC-2026-0620); build with stable rustc")
        print(f"Wrote {destination} ({destination.stat().st_size} bytes)", flush=True)

    record_commits(jni_dir, bundle_dir, rustc, abis)
    print("All requested Rust bundle Android archives are ready.")


def record_commits(jni_dir, bundle_dir, rustc, abis):
    """RUST_BUNDLE_COMMITS: per ABI, the toolchain and the commit of every library in its archive, as upstream's
    script writes it, plus tghub-sync (the core's pinned revision from Cargo.lock)."""
    def source_commit(path):
        try:
            commit = output(["git", "-C", jni_dir / path, "rev-parse", "--short=12", "HEAD"])
            dirty = output(["git", "-C", jni_dir / path, "status", "--porcelain", "--untracked-files=no"])
            return commit + ("-dirty" if dirty else "")
        except (subprocess.CalledProcessError, OSError):
            return "unknown"
    sources = ["rustc=" + output([rustc, "--version"]).split()[1]]
    for path in ("tlottie", "tinyasr", "tinylid", "wallet-engine", "mtproto-engine", "twidget/twidget",
                 "twidget/widget-sandbox"):
        sources.append(f"{path.split('/')[-1]}={source_commit(path)}")
    lock = (bundle_dir / "Cargo.lock").read_text(encoding="utf-8")
    marker = 'name = "tghub-sync-ffi"'
    if marker in lock:
        block = lock[lock.index(marker):].split("[[package]]")[0]
        revision = block.split("#")[-1].split('"')[0] if "#" in block else "path"
        sources.append(f"tghub-sync={revision[:12]}")
    record = jni_dir / "prebuild" / "include" / "RUST_BUNDLE_COMMITS"
    lines = record.read_text(encoding="utf-8").splitlines() if record.is_file() else []
    lines = [line for line in lines if line.split(" ")[0] not in abis]
    lines += [f"{abi} {' '.join(sources)}" for abi in abis]
    record.write_text("\n".join(sorted(lines)) + "\n", encoding="utf-8", newline="\n")
    print(f"Wrote {record}")


if __name__ == "__main__":
    main()
