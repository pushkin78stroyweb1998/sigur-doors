#!/usr/bin/env bash
# Логические тесты (протокол OIF + стор) на Linux в Docker swift, до облачной сборки.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
H="${TMPDIR:-/tmp}/doors-linux-tests"
rm -rf "$H"; mkdir -p "$H/Sources/Doors" "$H/Tests/DoorsTests"
cp "$ROOT"/App/Models/*.swift "$H/Sources/Doors/"
cp "$ROOT"/Tests/*.swift "$H/Tests/DoorsTests/"
cat > "$H/Package.swift" <<'EOF'
// swift-tools-version:5.9
import PackageDescription
let package = Package(name: "Doors", targets: [
  .target(name: "Doors", swiftSettings: [.unsafeFlags(["-swift-version", "5"])]),
  .testTarget(name: "DoorsTests", dependencies: ["Doors"], swiftSettings: [.unsafeFlags(["-swift-version", "5"])]),
])
EOF
docker run --rm -v "$H":/pkg -v "$ROOT":/app -w /pkg swift:6.1-noble bash -c '
  for f in $(find /app/App /app/Tests -name "*.swift"); do swiftc -parse "$f" || exit 1; done && swift test' 2>&1 \
  | grep -vE "^\[[0-9]+/" | grep -E "error:|warning: var|failed|Executed|passed \(|Test Suite" || true
