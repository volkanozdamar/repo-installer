# Release Installer (iyi CLI)

GitHub ve GitLab repolarının **son release**'lerini kontrol eden; mevcut işletim sistemi ve işlemci mimarisine uygun `.dmg` (macOS), `.exe` (Windows) veya `.AppImage` (Linux) paketini otomatik indirip kuran, zaten kurulu olan uygulamalar için yeni sürüm varsa kullanıcıya onay sorarak güncelleyen, **[iyi](https://github.com/iyilang/iyi)** ile yazılmış hafif ve sıfır dış bağımlılıklı yerel (native) terminal aracı.

## Özellikler

- **Saf iyi (Native CLI)**: JVM, Gradle, libcurl veya OpenSSL gerektirmez. `iyi`'nin yerleşik standart kütüphanesi (`std/http`, `std/tls`, `std/json`, `std/process`, `std/regex`) ile macOS, Linux ve Windows üzerinde doğrudan yerel ikili (binary) olarak derlenir ve çalışır.
- **GitHub & GitLab Desteği**:
  - `https://github.com/owner/repo`, `github:owner/repo`, `gh:owner/repo`, `owner/repo`
  - `https://gitlab.com/group/subgroup/repo`, `gitlab:group/repo`, `gl:group/repo` ve self-hosted GitLab sunucuları (`https://gitlab.sirket.com/ekip/app`)
- **Liste Yönetimi & İçe/Dışa Aktarma**:
  - Listeye repo ekleme (`add`), listeden çıkarma (`remove`), listeleme (`list`), `.txt` / `.json` dosyalarından toplu içe aktarma (`import`: birleştirme, `--update`, `--replace`), kayıtlı listeyi `.json` / `.txt` dosyasına veya standart çıktıya (`-`) dışa aktarma (`export`) ve etkileşimli terminal menüsü (`menu`).
- **Akıllı İşletim Sistemi & Mimari Eşleştirme**:
  - macOS → `.dmg` (`hdiutil` ile bağlar, `.app` paketini `/Applications` veya `~/Applications` içine `ditto` ile kurar, temizler)
  - Windows → `.exe` (kurulum sihirbazını çalıştırır veya portable `.exe`'yi yerleştirir)
  - Linux → `.AppImage` (`~/Applications/` içine kopyalar, `chmod +x`, `~/.local/bin` sembolik bağı ve `.desktop` kısayolu oluşturur)
  - İşlemci mimarisine (`arm64` / `x86_64` / `universal`) göre en doğru paketi seçer; `.sha256`, `.sig`, `.zsync` ve uninstaller dosyalarını eler.
- **Güncelleme Kontrolü**:
  - Kurulu uygulamalar `~/.release-installer/state.json` (Windows'ta `%LOCALAPPDATA%\ReleaseInstaller\state.json`) içinde izlenir ve diskteki varlığı doğrulanır.
  - Yeni sürüm tespit edildiğinde kullanıcıya `'<uygulama>' güncellensin mi? (eski -> yeni) [e/H]` diye sorar.

## Kurulum

### 1. Tek Komutla Kurulum (Önerilen)

Kurulum betikleri en son sürümü [GitHub Releases](https://github.com/volkanozdamar/repo-installer/releases) üzerinden indirir, `SHA256SUMS.txt` ile doğrular ve ikiliyi `PATH` üzerine kurar.

#### macOS (Apple Silicon / arm64) ve Linux (x86_64)

```bash
curl -fsSL https://raw.githubusercontent.com/volkanozdamar/repo-installer/main/install.sh | sh
```

- Varsayılan kurulum yolu: `~/.local/bin/release-installer`
- `~/.local/bin` `PATH` içinde değilse kabuk profilinize (`~/.zshrc` veya `~/.bashrc`) ekleyin:
  ```bash
  export PATH="$HOME/.local/bin:$PATH"
  ```
- İsteğe bağlı ortam değişkenleri:
  - `RELEASE_INSTALLER_PREFIX=/usr/local` — Özel kurulum öneki (`$PREFIX/bin/release-installer`)
  - `RELEASE_INSTALLER_VERSION=1.0.0` — Belirli bir sürümü kurar

#### Windows (x86_64 — PowerShell)

```powershell
irm https://raw.githubusercontent.com/volkanozdamar/repo-installer/main/install.ps1 | iex
```

- Varsayılan kurulum yolu: `%LOCALAPPDATA%\Programs\release-installer\release-installer.exe`
- Betik kurulum klasörünü kullanıcı `PATH` değişkenine otomatik ekler (yeni terminal açtıktan sonra `release-installer` komutu doğrudan çalışır).
- İsteğe bağlı parametreler / ortam değişkenleri:
  - `$env:RELEASE_INSTALLER_DIR` (veya `-InstallDir`) — Özel kurulum dizini
  - `$env:RELEASE_INSTALLER_VERSION` (veya `-Version`) — Belirli bir sürümü kurar
  - `-NoPath` — `PATH` değişkenini değiştirmeden kurar

---

### 2. Hazır Arşivlerden Manuel Kurulum (GitHub Releases)

Her `main` güncellemesi veya `v*` etiketi (tag) sonrası [GitHub Releases](https://github.com/volkanozdamar/repo-installer/releases) altında her platform için arşivler ve `SHA256SUMS.txt` yayınlanır:

#### macOS (arm64)
```bash
tar -xzf release-installer-<sürüm>-macos-arm64.tar.gz
mkdir -p ~/.local/bin
install -m 755 release-installer ~/.local/bin/release-installer
```

#### Linux (x86_64)
```bash
tar -xzf release-installer-<sürüm>-linux-x86_64.tar.gz
mkdir -p ~/.local/bin
install -m 755 release-installer ~/.local/bin/release-installer
# Sistem genelinde kurulum için:
# sudo install -m 755 release-installer /usr/local/bin/release-installer
```

#### Windows (x86_64 — PowerShell)
```powershell
Expand-Archive .\release-installer-<sürüm>-windows-x86_64.zip `
  -DestinationPath "$env:LOCALAPPDATA\Programs\release-installer" -Force

# Kullanıcı PATH'ine ekle:
$dir = "$env:LOCALAPPDATA\Programs\release-installer"
$userPath = [Environment]::GetEnvironmentVariable("Path", "User")
if ($userPath -notlike "*$dir*") {
  [Environment]::SetEnvironmentVariable("Path", "$userPath;$dir", "User")
}
```

---

### 3. Kaynaktan Derleyerek Kurulum (`iyi` ile)

Önce [iyilang/iyi](https://github.com/iyilang/iyi) derleyicisini kurun:

- **macOS / Linux:**
  ```bash
  curl -fsSL https://raw.githubusercontent.com/iyilang/iyi/master/install.sh | sh
  ```
- **Windows (PowerShell — Visual C++ Build Tools gerekir):**
  ```powershell
  irm https://raw.githubusercontent.com/iyilang/iyi/master/install.ps1 | iex
  ```

Ardından projeyi klonlayın, test edin ve derleyin:

#### macOS / Linux
```bash
git clone https://github.com/volkanozdamar/repo-installer.git
cd repo-installer
iyi test -v
iyi build --release -o release-installer main.iyi
mkdir -p ~/.local/bin
install -m 755 release-installer ~/.local/bin/release-installer
```

#### Windows (PowerShell)
```powershell
git clone https://github.com/volkanozdamar/repo-installer.git
cd repo-installer
iyi test -v
iyi build --release -o release-installer.exe main.iyi
New-Item -ItemType Directory -Force "$env:LOCALAPPDATA\Programs\release-installer" | Out-Null
Copy-Item .\release-installer.exe "$env:LOCALAPPDATA\Programs\release-installer\release-installer.exe" -Force
```

Derlemeden doğrudan çalıştırmak için:
```bash
iyi run main.iyi -- help
```

---

### Kaldırma (Uninstall)

- **macOS / Linux:**
  ```bash
  rm -f ~/.local/bin/release-installer
  # İsteğe bağlı olarak kayıtlı listeyi ve durumu silmek için:
  # rm -rf ~/.release-installer
  ```
- **Windows (PowerShell):**
  ```powershell
  Remove-Item -Recurse -Force "$env:LOCALAPPDATA\Programs\release-installer"
  # İsteğe bağlı olarak kayıtlı listeyi ve durumu silmek için:
  # Remove-Item -Recurse -Force "$env:LOCALAPPDATA\ReleaseInstaller"
  ```

## Kullanım

```bash
# Etkileşimli menüyü başlat
release-installer

# Yardım ve sürüm bilgisini göster
release-installer help
release-installer version

# Listeye repo ekle
release-installer add https://github.com/obsidianmd/obsidian-releases
release-installer add https://gitlab.com/group/project --name "My App" --pattern arm64

# Listeyi görüntüle
release-installer list

# Listeden çıkar (sıra numarası, ad, id veya URL ile; tümü için --all)
release-installer remove 1
release-installer remove --all

# Dosyadan repo listesini içe aktar (.txt veya .json)
release-installer import repos.example.txt
release-installer import repos-backup.json --update   # Mevcut repoların ad/desen bilgisini de güncelle
release-installer import repos-backup.json --replace  # Mevcut listeyi tamamen değiştir

# Kayıtlı repo listesini dışa aktar (.json veya .txt; format uzantıdan otomatik algılanır)
release-installer export repos-backup.json
release-installer export repos.txt
release-installer export - --format txt               # Dosya yerine standart çıktıya (stdout) yaz

# Son release'leri kontrol et, eksik olanı kur, kurulu olan için güncelleme sor
release-installer check

# Güncelleme onaylarını sormadan otomatik kabul et
release-installer check --yes

# Kayıtlı liste yerine tek seferlik bir liste dosyasıyla çalıştır
release-installer check --list repos.example.txt

# İndirmeden sadece kontrol et (dry-run)
release-installer check --dry-run

# Özel ayar/veri dizini ile çalıştır (varsayılan: ~/.release-installer)
release-installer --config /ozel/dizin check
```

### İsteğe Bağlı Ortam Değişkenleri

- `GITHUB_TOKEN`: GitHub API rate limitini artırmak veya özel repolara erişmek için.
- `GITLAB_TOKEN`: GitLab özel repolarına erişmek için.

## Proje Yapısı

```text
.
├── iyi.mod                    # iyi modül tanımı
├── main.iyi                   # CLI giriş noktası
├── install.sh                 # macOS & Linux tek komut kurulum betiği
├── install.ps1                # Windows (PowerShell) tek komut kurulum betiği
├── installer/
│   ├── cli.iyi                # CLI komutları ve etkileşimli menü
│   ├── manager.iyi            # Sürüm kontrolü ve kurulum/güncelleme akışı
│   ├── matcher.iyi            # OS ve CPU mimarisine göre asset eşleştirme
│   ├── model.iyi              # Veri modelleri ve hata türleri
│   ├── network.iyi            # GitHub & GitLab release API istemcisi (std/http + std/json)
│   ├── package_installer.iyi  # OS bazlı paket kurucu (.dmg, .exe, .AppImage)
│   ├── parser.iyi             # Repo URL / liste dosyası ayrıştırıcı ve biçimlendirici
│   ├── platform.iyi           # Platform algılama, dosya ve süreç işlemleri (std/process)
│   ├── storage.iyi            # Repo listesi ve kurulu uygulama durumu yönetimi
│   └── version.iyi            # SemVer / sürüm karşılaştırma
└── test/
    ├── cli_and_manager_test.iyi
    ├── matcher_test.iyi
    ├── network_test.iyi
    ├── parser_test.iyi
    └── version_test.iyi
```
