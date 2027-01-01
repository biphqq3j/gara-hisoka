"""Print a reproducible list of Android dependencies without local build paths."""
import json
import subprocess
from pathlib import Path

root = Path(__file__).resolve().parents[1]
meta = json.loads(subprocess.check_output([
    "cargo", "metadata", "--format-version", "1", "--locked",
    "--filter-platform", "armv7-linux-androideabi",
], cwd=root / "client/native"))

def repository(package):
    source = package["source"]
    if source is None:
        directory = Path(package["manifest_path"]).relative_to(root / "third_party").parts[0]
        checkout = root / "third_party" / directory
        revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=checkout, text=True).strip()
        name = {"presage": "presage", "service": "libsignal-service-rs", "rusqlite": "rusqlite"}[directory]
        return f"https://github.com/whisperfish/{name}/tree/{revision}"
    if source.startswith("git+https://github.com/"):
        url, revision = source[4:].split("#")
        return url.split("?")[0].removesuffix(".git") + "/tree/" + revision
    if not source.startswith("registry+https://github.com/rust-lang/crates.io-index"):
        raise ValueError("Unrecognized dependency source")
    return "https://crates.io/crates/{name}/{version}".format(**package)

packages = [p for p in meta["packages"] if p["id"] != meta["resolve"]["root"]]
print("# Rust の依存一覧\n")
print(f"通信版の依存関係は {len(packages)} 件。ビルド用の依存も含みます。")
print("宣言は Cargo の記載を転記しています。例外や個別の条件は [THIRD_PARTY.md](THIRD_PARTY.md) を参照してください。\n")
print("| パッケージ | 版 | ライセンス宣言 |")
print("|---|---|---|")
for p in sorted(packages, key=lambda p: (p["name"].lower(), p["version"])):
    license_id = p["license"] or "未記載"
    print(f"| [{p['name']}]({repository(p)}) | {p['version']} | {license_id} |")
