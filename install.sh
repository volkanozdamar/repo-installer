#!/bin/sh
# Release Installer — macOS (arm64) ve Linux (x86_64) tek komut kurulum betiği.
#
# Kullanım:
#   curl -fsSL https://raw.githubusercontent.com/volkanozdamar/repo-installer/main/install.sh | sh
#
# İsteğe bağlı ortam değişkenleri:
#   RELEASE_INSTALLER_PREFIX    Kurulum öneki (varsayılan: ~/.local -> ~/.local/bin/release-installer)
#   RELEASE_INSTALLER_VERSION   Belirli bir sürümü kur (örn: 1.0.0; varsayılan: en son sürüm)
#   RELEASE_INSTALLER_BASE_URL  Özel indirme kaynağı (https:// veya test için file://)

set -eu

say() { printf '%s\n' "$*" >&2; }
die() { say "install.sh: hata: $*"; exit 1; }

fetch() {
  url="$1"
  shift
  case "$url" in
    file://*) curl "$@" "$url" ;;
    *) curl --proto '=https' --proto-redir '=https' --tlsv1.2 "$@" "$url" ;;
  esac
}

sha256_file() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{ print $1 }'
  elif command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$1" | awk '{ print $1 }'
  else
    die "SHA256 doğrulaması için sha256sum veya shasum gerekli"
  fi
}

main() {
  repo="volkanozdamar/repo-installer"
  prefix="${RELEASE_INSTALLER_PREFIX:-$HOME/.local}"
  version="${RELEASE_INSTALLER_VERSION:-}"

  for tool in curl tar awk; do
    command -v "$tool" >/dev/null 2>&1 || die "'$tool' bulunamadı; lütfen kurun"
  done

  os="$(uname -s)"
  arch="$(uname -m)"
  case "$os-$arch" in
    Darwin-arm64)  target="macos-arm64" ;;
    Linux-x86_64)  target="linux-x86_64" ;;
    *)
      die "Hazır ikili paket şu an macOS (arm64) ve Linux (x86_64) için yayınlanıyor (algılanan: $os $arch). Kaynaktan derlemek için README.md dosyasına bakın."
      ;;
  esac

  if [ -z "$version" ]; then
    tag_url="$(fetch "https://github.com/$repo/releases/latest" -fsSLI -o /dev/null -w '%{url_effective}')" ||
      die "En son sürüm çözümlenemedi ($repo)"
    version="${tag_url##*/tag/v}"
    [ "$version" != "$tag_url" ] || die "Beklenmeyen yönlendirme adresi: $tag_url"
  fi
  version="${version#v}"

  asset="release-installer-${version}-${target}.tar.gz"
  base="${RELEASE_INSTALLER_BASE_URL:-https://github.com/$repo/releases/download/v$version}"
  case "$base" in
    https://* | file://*) ;;
    *) die "RELEASE_INSTALLER_BASE_URL yalnızca https:// veya file:// olabilir: $base" ;;
  esac

  bin_dir="$prefix/bin"
  mkdir -p "$bin_dir" 2>/dev/null && [ -w "$bin_dir" ] ||
    die "$bin_dir dizinine yazılamıyor; yazılabilir bir RELEASE_INSTALLER_PREFIX belirleyin"

  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT

  say "release-installer v$version ($target) indiriliyor..."
  fetch "$base/$asset" -fSL -o "$tmp/$asset" || die "İndirme başarısız: $base/$asset"

  say "SHA256SUMS.txt doğrulanıyor..."
  fetch "$base/SHA256SUMS.txt" -fsSL -o "$tmp/SHA256SUMS.txt" ||
    die "SHA256SUMS.txt indirilemedi ($base/SHA256SUMS.txt); doğrulanmayan paket kurulmadı"

  expected="$(awk -v name="$asset" '$2 == name || $2 == "*" name { print $1; exit }' "$tmp/SHA256SUMS.txt")"
  [ -n "$expected" ] || die "SHA256SUMS.txt içinde $asset kaydı bulunamadı"

  actual="$(sha256_file "$tmp/$asset")"
  [ "$actual" = "$expected" ] ||
    die "$asset SHA256 doğrulaması başarısız (beklenen: $expected, hesaplanan: $actual)"
  say "Doğrulandı: sha256 $actual"

  tar -xzf "$tmp/$asset" -C "$tmp"
  [ -f "$tmp/release-installer" ] || die "Arşiv içinde release-installer ikilisi bulunamadı"

  cp "$tmp/release-installer" "$bin_dir/release-installer"
  chmod 755 "$bin_dir/release-installer"

  installed_ver="$("$bin_dir/release-installer" version)" ||
    die "$bin_dir/release-installer çalıştırılamadı"

  say "Kuruldu: $bin_dir/release-installer ($installed_ver)"

  case ":$PATH:" in
    *":$bin_dir:"*) ;;
    *)
      say ""
      say "Not: $bin_dir PATH içinde görünmüyor. Kabuk profilinize (~/.zshrc veya ~/.bashrc) ekleyin:"
      say "  export PATH=\"$bin_dir:\$PATH\""
      ;;
  esac
}

main "$@"
