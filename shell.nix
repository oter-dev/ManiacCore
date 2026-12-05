{ pkgs ? import <nixpkgs> {} }:
let
  libs = with pkgs; [
    libGL
    libglvnd
    xorg.libX11
    xorg.libXext
    xorg.libXcursor
    xorg.libXrandr
    xorg.libXi
    xorg.libXxf86vm
    openal
    pulseaudio
    alsa-lib
    glfw
  ];
in
pkgs.mkShell {
  packages = [ pkgs.jdk21 pkgs.gradle ];
  JAVA_HOME = "${pkgs.jdk21.home}";
  LD_LIBRARY_PATH = "/run/opengl-driver/lib:${pkgs.lib.makeLibraryPath libs}";
}