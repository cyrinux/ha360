# Build env for the HA360 Android app: JDK 17, Gradle, Android SDK 35.
# Usage: NIXPKGS_ACCEPT_ANDROID_SDK_LICENSE=1 nix-shell
{ pkgs ? import <nixpkgs> { config = { allowUnfree = true; android_sdk.accept_license = true; }; } }:
let
  android = pkgs.androidenv.composeAndroidPackages {
    platformVersions = [ "35" ];
    buildToolsVersions = [ "35.0.0" ];
    includeEmulator = false;
    includeSystemImages = false;
    includeNDK = false;
  };
  sdk = android.androidsdk;
  buildTools = "${sdk}/libexec/android-sdk/build-tools/35.0.0";
  # Google ships aapt2 for x86_64 only. On aarch64 hosts, relink it against
  # x86_64 glibc/libgcc from the binary cache and let qemu-user binfmt run it.
  x86 = import pkgs.path { system = "x86_64-linux"; };
  aapt2 =
    if pkgs.stdenv.hostPlatform.isx86_64 then "${buildTools}/aapt2"
    else "${pkgs.runCommand "aapt2-x86_64-qemu" { nativeBuildInputs = [ pkgs.patchelf ]; } ''
      install -Dm755 ${buildTools}/aapt2 $out/bin/aapt2
      patchelf --set-interpreter ${x86.glibc}/lib/ld-linux-x86-64.so.2 \
        --set-rpath ${x86.glibc}/lib:${x86.gcc.cc.lib}/lib $out/bin/aapt2
    ''}/bin/aapt2";
in
pkgs.mkShell {
  packages = [ pkgs.jdk17 pkgs.gradle sdk ];
  ANDROID_HOME = "${sdk}/libexec/android-sdk";
  ANDROID_SDK_ROOT = "${sdk}/libexec/android-sdk";
  JAVA_HOME = pkgs.jdk17.home;
  # Use our runnable aapt2 instead of the dynamically linked one AGP pulls from Maven.
  GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${aapt2}";
  AAPT2 = aapt2;
}
