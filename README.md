# Release Installer (Kotlin Multiplatform)

GitHub ve GitLab repolarının **son release**'lerini kontrol eden; mevcut işletim sistemi ve işlemci mimarisine uygun `.dmg` (macOS), `.exe` (Windows) veya `.AppImage` (Linux) paketini otomatik indirip kuran, zaten kurulu olan uygulamalar için yeni sürüm varsa kullanıcıya onay sorarak güncelleyen **Kotlin Multiplatform (KMP)** CLI uygulaması.

## Özellikler

- **Sadece Kotlin Multiplatform**: `jvm`, `macosArm64`, `macosX64`, `linuxX64` ve `mingwX64` hedeflerini destekler.
- **GitHub & GitLab Desteği**:
  - `https://github.com/owner/repo`, `github:owner/repo`, `owner/repo`
  - `https://gitlab.com/group/subgroup/repo`, `gitlab:group/repo` ve self-hosted GitLab sunucuları (`https://gitlab.sirket.com/ekip/app`)
- **Liste Yönetimi & İçe/Dışa Aktarma**:
  - Listeye repo ekleme (`add`), listeden çıkarma (`remove`), listeleme (`list`), `.txt` / `.json` dosyalarından toplu içe aktarma (`import`: birleştirme, `--update`, `--replace`), kayıtlı listeyi `.json` / `.txt` dosyasına veya standart çıktıya (`-`) dışa aktarma (`export`) ve etkileşimli menü (`menu`).
- **Akıllı İşletim Sistemi & Mimari Eşleştirme**:
  - macOS → `.dmg` (`hdiutil` ile bağlar, `.app` paketini `/Applications` veya `~/Applications` içine `ditto` ile kurar, temizler)
  - Windows → `.exe` (kurulum sihirbazını çalıştırır veya portable `.exe`'yi yerleştirir)
  - Linux → `.AppImage` (`~/Applications/` içine kopyalar, `chmod +x`, `~/.local/bin` sembolik bağı ve `.desktop` kısayolu oluşturur)
  - İşlemci mimarisine (`arm64` / `x86_64` / `universal`) göre en doğru paketi seçer; `.sha256`, `.sig`, `.zsync` ve uninstaller dosyalarını eler.
- **Güncelleme Kontrolü**:
  - Kurulu uygulamalar `~/.release-installer/state.json` (Windows'ta `%LOCALAPPDATA%\ReleaseInstaller\state.json`) içinde izlenir ve diskteki varlığı doğrulanır.
  - Yeni sürüm tespit edildiğinde kullanıcıya `"<uygulama>" güncellensin mi? (eski -> yeni) [e/H]` diye sorar.

## Kurulum (Hazır Paketler — GitHub Releases)

Her `main` güncellemesi veya `v*` etiketi (tag) sonrası [GitHub Releases](https://github.com/volkanozdamar/repo-installer/releases) altında kurulum dosyaları otomatik yayınlanır:

- **macOS (Apple Silicon / Intel):** `release-installer-<sürüm>-macos-arm64.dmg` veya `release-installer-<sürüm>-macos-x64.dmg`
  - `.dmg` dosyasını açıp `Release Installer.app` uygulamasını `Applications` klasörüne sürükleyin.
  - Uygulamaya çift tıkladığınızda Terminal otomatik açılır ve etkileşimli menü başlar.
  - Komut satırından doğrudan erişmek için isterseniz sembolik bağ oluşturabilirsiniz:
    ```bash
    ln -sf "/Applications/Release Installer.app/Contents/MacOS/release-installer" /usr/local/bin/release-installer
    ```
- **Windows (x64):**
  - **Kurulum Sihirbazı:** `release-installer-<sürüm>-windows-x64-setup.exe` (Başlat Menüsü kısayolu ve otomatik `PATH` entegrasyonu ile kurar).
  - **Portable:** `release-installer-<sürüm>-windows-x64-portable.exe` (kurulum gerektirmeden doğrudan çalışır).
- **Linux (x64):**
  - **AppImage:** `release-installer-<sürüm>-linux-x64.AppImage` (`chmod +x` yapıp doğrudan çalıştırabilirsiniz).
  - **Arşiv (CLI):** `release-installer-<sürüm>-linux-x64.tar.gz` (içindeki `release-installer` ikilisini `/usr/local/bin` altına çıkarıp kullanabilirsiniz; sistemde `libcurl4` gerektirir).
- **JVM (Platform bağımsız):** `release-installer-<sürüm>-all.jar`

## Derleme, Paketleme ve Test

```bash
# Testleri çalıştır (JVM + macOS native)
./gradlew jvmTest macosArm64Test

# macOS .dmg kurulum paketleri üret (build/dist/ altına)
./gradlew packageMacosArm64Dmg
./gradlew packageMacosX64Dmg

# Windows portable .exe üret (build/dist/ altına)
./gradlew packageWindowsPortableExe

# Windows Inno Setup kurulum sihirbazı .exe üret (Windows + Inno Setup 6 üzerinde)
./gradlew packageWindowsSetupExe

# Linux x64 paketleri üret (Linux + libcurl4-openssl-dev üzerinde)
./gradlew packageLinuxX64TarGz
./gradlew packageLinuxX64AppImage

# JVM üzerinden doğrudan çalıştır
./gradlew runJvm
./gradlew runJvm -PappArgs="check --dry-run"

# Native binary üret (hedef platforma göre)
./gradlew linkReleaseExecutableMacosArm64   # macOS Apple Silicon
./gradlew linkReleaseExecutableMacosX64     # macOS Intel
./gradlew linkReleaseExecutableLinuxX64     # Linux x86_64
./gradlew linkReleaseExecutableMingwX64     # Windows x86_64
# Örnek çıktı: build/bin/macosArm64/releaseExecutable/release-installer.kexe

# Çalıştırılabilir JVM Fat JAR üret
./gradlew jvmFatJar
# Çıktı: build/libs/release-installer-1.0.0-all.jar
java -jar build/libs/release-installer-1.0.0-all.jar
```

## Kullanım

```bash
# Etkileşimli menüyü başlat
./build/bin/macosArm64/releaseExecutable/release-installer.kexe

# Yardım mesajını göster
release-installer help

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
src/
├── commonMain/kotlin/com/installer/
│   ├── cli/         # CLI komutları ve etkileşimli menü
│   ├── installer/   # OS bazlı paket kurucu (.dmg, .exe, .AppImage)
│   ├── matcher/     # OS ve CPU mimarisine göre asset eşleştirme
│   ├── model/       # Veri modelleri
│   ├── network/     # GitHub & GitLab release API istemcisi (Ktor)
│   ├── parser/      # Repo URL / liste dosyası ayrıştırıcı
│   ├── platform/    # Platform bağımsız expect tanımları
│   ├── service/     # Sürüm kontrolü ve kurulum/güncelleme akışı
│   ├── storage/     # Repo listesi ve kurulu uygulama durumu yönetimi
│   └── version/     # SemVer / sürüm karşılaştırma
├── jvmMain/         # JVM platform implementasyonu
├── macosMain/       # macOS platform implementasyonu
├── linuxMain/       # Linux platform implementasyonu
├── mingwMain/       # Windows platform implementasyonu
└── commonTest/      # Birim ve CLI testleri
```
