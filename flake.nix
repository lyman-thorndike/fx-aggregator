{
  description = "fx-aggregator development shell";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { self, nixpkgs }:
    let
      systems = [ "aarch64-darwin" "x86_64-darwin" "aarch64-linux" "x86_64-linux" ];
      forAllSystems = f: nixpkgs.lib.genAttrs systems (system: f nixpkgs.legacyPackages.${system});
    in
    {
      devShells = forAllSystems (pkgs:
        let jdk = pkgs.jdk21_headless;
        in {
          default = pkgs.mkShell {
            # The Gradle wrapper brings Gradle itself; the shell only supplies the JDK.
            packages = [ jdk ];
            JAVA_HOME = jdk.home;
          };
        });
    };
}
