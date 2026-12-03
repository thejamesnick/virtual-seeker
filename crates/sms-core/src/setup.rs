//! `sms setup`: installs everything and builds the virtual Seeker. Safe to run again (each step
//! is skipped when already done).

use std::path::PathBuf;
use std::process::{Command, Stdio};

use anyhow::{Context, Result, bail};

use crate::emulator::{self, StartOptions};
use crate::{home, identity, java, paths, profile, sdk_repo, seedvault, theme, util, AndroidSdk, SmsPaths};

#[derive(Debug, Clone)]
pub struct SetupOptions {
    pub avd: String,
    /// The user agreed to Google's Android SDK license terms (the CLI asks first).
    pub accept_licenses: bool,
    /// Delete and recreate the AVD (factory-fresh virtual Seeker).
    pub recreate_avd: bool,
    pub seed_vault_apk: Option<PathBuf>,
    /// Don't install (or build) the Seed Vault Simulator.
    pub skip_seed_vault: bool,
    /// Only install tools and create the AVD; don't boot it to apply identity/apps.
    pub skip_device: bool,
}

/// Where we look for the Seed Vault Simulator APK (no official prebuilt exists).
pub fn find_seed_vault_apk(sms: &SmsPaths) -> Option<PathBuf> {
    let mut candidates = Vec::new();
    if let Some(p) = std::env::var_os("SMS_SEED_VAULT_APK") {
        candidates.push(PathBuf::from(p));
    }
    candidates.push(sms.apks().join(profile::SEED_VAULT_APK_NAME));
    candidates.push(PathBuf::from("vendor/seed-vault-sdk/SeedVaultSimulator/build/outputs/apk/debug/SeedVaultSimulator-debug.apk"));
    candidates.into_iter().find(|p| p.is_file())
}

/// Where we look for the SMS Test Wallet APK.
pub fn find_sms_wallet_apk(sms: &SmsPaths) -> Option<PathBuf> {
    let mut candidates = Vec::new();
    if let Some(p) = std::env::var_os("SMS_WALLET_APK") {
        candidates.push(PathBuf::from(p));
    }
    candidates.push(sms.apks().join(profile::SMS_WALLET_APK_NAME));
    candidates.push(PathBuf::from("android/sms-wallet/app/build/outputs/apk/release/app-release.apk"));
    candidates.into_iter().find(|p| p.is_file())
}

/// Where we look for the Seeker Playground APK.
pub fn find_playground_apk(sms: &SmsPaths) -> Option<PathBuf> {
    let mut candidates = Vec::new();
    if let Some(p) = std::env::var_os("SMS_PLAYGROUND_APK") {
        candidates.push(PathBuf::from(p));
    }
    candidates.push(sms.apks().join(profile::PLAYGROUND_APK_NAME));
    candidates.push(PathBuf::from("android/sms-playground/build/outputs/apk/release/playground-release.apk"));
    candidates.into_iter().find(|p| p.is_file())
}

/// Builds the SMS Test Wallet and the Seeker Playground from `android/sms-wallet` (when run from the
/// repo) and caches both APKs. Returns the wallet APK.
fn build_sms_wallet_apk(sms: &SmsPaths, sdk: &AndroidSdk, java: &java::Java) -> Result<Option<PathBuf>> {
    let project = PathBuf::from("android/sms-wallet");
    if !project.join("gradlew").is_file() {
        return Ok(None);
    }
    std::fs::write(project.join("local.properties"), format!("sdk.dir={}\n", sdk.root.display()))?;
    let status = Command::new(project.join("gradlew"))
        .args(["--no-daemon", "-q", ":app:assembleRelease", ":playground:assembleRelease"])
        .current_dir(&project)
        .env("JAVA_HOME", &java.home)
        .env("ANDROID_HOME", &sdk.root)
        .stdin(Stdio::null())
        .status()
        .context("running gradle for the SMS Test Wallet")?;
    if !status.success() {
        bail!("building the SMS Test Wallet failed (see Gradle output above)");
    }
    let built = project.join("app/build/outputs/apk/release/app-release.apk");
    let cached = sms.apks().join(profile::SMS_WALLET_APK_NAME);
    std::fs::copy(&built, &cached)?;
    let playground = PathBuf::from("android/sms-playground/build/outputs/apk/release/playground-release.apk");
    if playground.is_file() {
        std::fs::copy(&playground, sms.apks().join(profile::PLAYGROUND_APK_NAME))?;
    }
    Ok(Some(cached))
}

fn require_java() -> Result<java::Java> {
    java::find().context("Java (JDK 17+) is needed only to build APKs from source; install a JDK or pass a prebuilt APK")
}

/// The release build puts the hash of every APK into the `sms` program itself ("name=hash,name=hash").
const APK_HASHES: Option<&str> = option_env!("SMS_APK_SHA256");

fn apk_hash<'a>(hashes: Option<&'a str>, apk_name: &str) -> Option<&'a str> {
    hashes?.split(',').find_map(|e| e.split_once('=').filter(|(n, _)| *n == apk_name).map(|(_, h)| h)).filter(|h| h.len() == 64)
}

/// `None` = nothing to download (a build without hashes, or the network failed). A wrong file is an error.
fn try_download_release_apk(sms: &SmsPaths, apk_name: &str) -> Result<Option<PathBuf>> {
    let Some(hash) = apk_hash(APK_HASHES, apk_name) else { return Ok(None) };
    let base = std::env::var("SMS_RELEASE_URL").unwrap_or_else(|_| profile::RELEASES_BASE_URL.to_string());
    download_checked(&format!("{}/{apk_name}", base.trim_end_matches('/')), &sms.apks().join(apk_name), hash)
}

fn download_checked(url: &str, dest: &std::path::Path, hash: &str) -> Result<Option<PathBuf>> {
    // Only a checked file ever gets the real name.
    let tmp = dest.with_extension("unchecked");
    if util::download(url, &tmp).is_err() {
        return Ok(None);
    }
    util::verify(&tmp, 256, hash)?;
    std::fs::rename(&tmp, dest)?;
    Ok(Some(dest.to_path_buf()))
}

pub fn run(sms: &SmsPaths, opts: &SetupOptions, log: &mut dyn FnMut(&str)) -> Result<()> {
    sms.ensure()?;

    let sdk = AndroidSdk::find_or_default(sms);
    std::fs::create_dir_all(&sdk.root)?;
    log(&format!("Android SDK: {}", sdk.root.display()));

    if !sdk.licenses_accepted() {
        if !opts.accept_licenses {
            bail!("Google's Android SDK license must be accepted first");
        }
        log("Recording Android SDK license acceptance");
        sdk_repo::write_licenses(&sdk)?;
    }

    let missing: Vec<String> = profile::required_packages().into_iter().filter(|p| !sdk.has_package(p)).collect();
    if missing.is_empty() {
        log("Android packages already installed");
    } else {
        log(&format!("Installing {} (no Java required; the system image is ~2 GB)", missing.join(", ")));
        sdk_repo::install_missing(&sdk, sms, &missing, log)?;
    }

    if opts.recreate_avd || !emulator::avd_exists(&opts.avd) {
        log(&format!("Creating virtual device '{}'", opts.avd));
        if emulator::find_running(&sdk, &opts.avd).is_some() {
            bail!("'{}' is running; stop it with `sms stop` before recreating it", opts.avd);
        }
        sdk_repo::create_avd_direct(&paths::avd_home()?, &opts.avd)?;
    }
    log("Applying the Seeker hardware profile (1200x2670, density 480, host GPU)");
    emulator::apply_hardware_profile(&opts.avd)?;
    log("Installing the Seeker-style phone frame (skin)");
    theme::install_skin(sms, &opts.avd)?;

    let seed_vault_apk = if opts.skip_seed_vault {
        None
    } else {
        Some(match opts.seed_vault_apk.clone().or_else(|| find_seed_vault_apk(sms)) {
            Some(apk) => cache_seed_vault_apk(sms, &apk)?,
            None => {
                log("Checking for prebuilt Seed Vault Simulator APK");
                if let Some(apk) = try_download_release_apk(sms, profile::SEED_VAULT_APK_NAME)? {
                    apk
                } else {
                    log("Building the Seed Vault Simulator from solana-mobile/seed-vault-sdk (first time: ~5 min, downloads ~1 GB)");
                    let java = require_java()?;
                    build_seed_vault_apk(sms, &sdk, &java)?
                }
            }
        })
    };

    let sms_wallet_apk = match find_sms_wallet_apk(sms) {
        Some(apk) => {
            let cached = sms.apks().join(profile::SMS_WALLET_APK_NAME);
            if apk != cached {
                std::fs::copy(&apk, &cached)?;
            }
            Some(cached)
        }
        None => {
            if let Some(apk) = try_download_release_apk(sms, profile::SMS_WALLET_APK_NAME)? {
                log("Downloaded prebuilt SMS Test Wallet APK");
                Some(apk)
            } else if PathBuf::from("android/sms-wallet/gradlew").is_file() {
                log("Building the SMS Test Wallet (android/sms-wallet)");
                let java = require_java()?;
                build_sms_wallet_apk(sms, &sdk, &java)?
            } else {
                None
            }
        }
    };

    let playground_apk = match find_playground_apk(sms) {
        Some(apk) => Some(apk),
        None => {
            if let Some(apk) = try_download_release_apk(sms, profile::PLAYGROUND_APK_NAME)? {
                log("Downloaded prebuilt Seeker Playground APK");
                Some(apk)
            } else if PathBuf::from("android/sms-wallet/gradlew").is_file() {
                log("Building the Seeker Playground (android/sms-playground)");
                let java = require_java()?;
                build_sms_wallet_apk(sms, &sdk, &java)?;
                find_playground_apk(sms)
            } else {
                None
            }
        }
    };

    if opts.skip_device {
        return Ok(());
    }

    let was_running = emulator::find_running(&sdk, &opts.avd).is_some();
    if !was_running {
        log("Booting the virtual Seeker in the background");
    }
    let adb = emulator::start(&sdk, sms, &StartOptions { avd: opts.avd.clone(), headless: true, ..Default::default() })?;

    log("Applying the Seeker identity (model/brand/manufacturer)");
    if identity::apply_seeker_identity(&adb)? {
        log("  identity changed to Seeker / solanamobile / Solana Mobile Inc.");
    } else {
        log("  already a Seeker");
    }

    log("Applying the Seeker display (camera-hole cutout, rounded corners, status bar)");
    if !identity::install_display_overlay(&adb)? {
        log("  already applied");
    }

    match seed_vault_apk {
        Some(apk) if !identity::is_privileged(&adb, profile::SEED_VAULT_PACKAGE) => {
            log("Installing Seed Vault Simulator as a privileged system app");
            identity::install_privileged_app(&adb, &apk, "SeedVaultSimulator")?;
        }
        Some(_) => log("Seed Vault Simulator already installed (privileged)"),
        None => log("Skipping Seed Vault Simulator (--no-seed-vault)"),
    }

    if adb.has_package(profile::SEED_VAULT_PACKAGE) {
        if seedvault::import_test_seed(&adb)? {
            log(&format!(
                "Loaded the public test seed '{}' into Seed Vault (PIN {}). Test funds only!",
                seedvault::TEST_SEED_NAME,
                seedvault::TEST_SEED_PIN
            ));
        } else {
            log("Seed Vault already has seeds; left them unchanged");
        }
    }

    match sms_wallet_apk {
        Some(apk) => {
            log("Installing the SMS Test Wallet (MWA wallet backed by Seed Vault)");
            adb.install(&apk)?;
            adb.shell(&format!("pm grant {} com.solanamobile.seedvault.ACCESS_SEED_VAULT", profile::SMS_WALLET_PACKAGE))?;
            // One MWA wallet, like a real Seeker: no "choose a wallet" dialog.
            if adb.has_package(profile::FAKEWALLET_PACKAGE) {
                adb.shell(&format!("pm disable-user --user 0 {}", profile::FAKEWALLET_PACKAGE))?;
                log("  disabled the generic fakewallet so apps use the SMS Test Wallet");
            }
        }
        None => {
            log("SMS Test Wallet not available (run setup from the repo to build it); using the generic fakewallet");
            let wallet_apk = sms.apks().join("fakewallet-v1-release.apk");
            if !wallet_apk.is_file() {
                log("Downloading the MWA test wallet (fakewallet)");
                util::download(profile::FAKEWALLET_URL, &wallet_apk)?;
            }
            if adb.has_package(profile::FAKEWALLET_PACKAGE) {
                log("MWA test wallet already installed");
            } else {
                log("Installing the MWA test wallet");
                adb.install(&wallet_apk)?;
            }
        }
    }

    match playground_apk {
        Some(apk) => {
            log("Installing the Seeker Playground (test dApp: sign-in, sign, send, airdrop)");
            adb.install(&apk)?;
        }
        None => log("Seeker Playground not available (run setup from the repo to build it)"),
    }

    log("Applying the Seeker theme (light mode, Seeker wallpaper, colors from the wallpaper)");
    if !theme::apply_device_theme(&adb)? {
        log("  wallpaper skipped (needs the SMS Test Wallet app)");
    }

    log("Arranging the home screen: Solana apps in the real Seeker spots + dock");
    let placed = home::apply_seeker_home(&adb)?;
    log(&format!("  {placed} icons placed"));

    if !was_running {
        log("Shutting the virtual Seeker down");
        emulator::stop(&sdk, sms, &opts.avd)?;
    }
    Ok(())
}

/// seed-vault-sdk commit we build and tested (2026-10-14). Pinned so builds are reproducible.
pub const SEED_VAULT_SDK_REPO: &str = "https://github.com/solana-mobile/seed-vault-sdk.git";
pub const SEED_VAULT_SDK_COMMIT: &str = "efb0e6f37779fc46d3ceb7895462e865d4303425";

/// Copies an APK into `~/.sms/apks/SeedVaultSimulator.apk` so later runs find it from any folder.
fn cache_seed_vault_apk(sms: &SmsPaths, apk: &std::path::Path) -> Result<PathBuf> {
    let cached = sms.apks().join(profile::SEED_VAULT_APK_NAME);
    if apk != cached {
        std::fs::copy(apk, &cached).with_context(|| format!("copying {}", apk.display()))?;
    }
    Ok(cached)
}

/// Fetches seed-vault-sdk at the pinned commit into `~/.sms/src` and builds the simulator with Gradle.
fn build_seed_vault_apk(sms: &SmsPaths, sdk: &AndroidSdk, java: &java::Java) -> Result<PathBuf> {
    util::which("git").context("git is needed to fetch seed-vault-sdk")?;
    let src = sms.home.join("src/seed-vault-sdk");
    if !src.join("gradlew").exists() {
        std::fs::create_dir_all(&src)?;
        let git = |args: &[&str]| util::run(Command::new("git").arg("-C").arg(&src).args(args));
        git(&["init", "-q"])?;
        git(&["fetch", "-q", "--depth", "1", SEED_VAULT_SDK_REPO, SEED_VAULT_SDK_COMMIT])?;
        git(&["checkout", "-q", "FETCH_HEAD"])?;
    }
    std::fs::write(src.join("local.properties"), format!("sdk.dir={}\n", sdk.root.display()))?;
    let status = Command::new(src.join("gradlew"))
        .args(["--no-daemon", "-q", ":SeedVaultSimulator:assembleDebug"])
        .current_dir(&src)
        .env("JAVA_HOME", &java.home)
        .env("ANDROID_HOME", &sdk.root)
        .stdin(Stdio::null())
        .status()
        .context("running gradle")?;
    if !status.success() {
        bail!("building the Seed Vault Simulator failed (see Gradle output above)");
    }
    let built = src.join("SeedVaultSimulator/build/outputs/apk/debug/SeedVaultSimulator-debug.apk");
    cache_seed_vault_apk(sms, &built)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn finds_the_hash_for_one_apk() {
        let h = "a".repeat(64);
        let all = format!("A.apk={h},B.apk=short");
        assert_eq!(apk_hash(Some(&all), "A.apk"), Some(h.as_str()));
        assert_eq!(apk_hash(Some(&all), "B.apk"), None);
        assert_eq!(apk_hash(Some(&all), "C.apk"), None);
        assert_eq!(apk_hash(None, "A.apk"), None);
    }

    #[test]
    fn a_swapped_download_never_gets_the_real_name() {
        let dir = std::env::temp_dir().join(format!("sms-dl-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("src"), "abc").unwrap();
        let url = format!("file://{}", dir.join("src").display());
        let dest = dir.join("A.apk");
        assert!(download_checked(&url, &dest, &"0".repeat(64)).is_err());
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 1);
        let ok = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        assert_eq!(download_checked(&url, &dest, ok).unwrap(), Some(dest.clone()));
        assert_eq!(download_checked("file:///nope", &dest, ok).unwrap(), None);
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
