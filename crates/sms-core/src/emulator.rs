use std::fs::File;
use std::os::unix::process::CommandExt;
use std::path::PathBuf;
use std::process::{Command, Stdio};
use std::time::Duration;

use anyhow::{Context, Result, bail};

use crate::adb::{self, Adb};
use crate::{paths, profile, util, AndroidSdk, SmsPaths};

pub const BOOT_TIMEOUT: Duration = Duration::from_secs(300);

#[derive(Debug, Clone)]
pub struct StartOptions {
    pub avd: String,
    /// No emulator window (CI / desktop app streaming).
    pub headless: bool,
    /// `host` (Mac/PC GPU, default; `SMS_GPU` changes the default `sms setup` uses) or `swiftshader_indirect` (software).
    pub gpu: String,
    /// Factory-reset user data on this boot.
    pub wipe: bool,
    /// Skip quick-boot snapshot on this boot (cold boot from disk).
    pub cold: bool,
}

impl Default for StartOptions {
    fn default() -> Self {
        Self { avd: profile::avd_name(), headless: false, gpu: std::env::var("SMS_GPU").unwrap_or_else(|_| "host".into()), wipe: false, cold: false }
    }
}

/// Our own snapshot. The emulator's automatic one is never used: after a crash it can be older than the disk.
const SNAPSHOT: &str = "sms_clean";

/// Every disk file of the AVD with its size and time. Any later run of the phone changes it.
fn disk_state(avd: &str) -> Option<String> {
    let mut lines = Vec::new();
    for e in std::fs::read_dir(avd_dir(avd).ok()?).ok()?.flatten() {
        let name = e.file_name().to_string_lossy().into_owned();
        if !(name.ends_with(".qcow2") || name.ends_with(".img")) {
            continue;
        }
        let m = e.metadata().ok()?;
        let t = m.modified().ok()?.duration_since(std::time::UNIX_EPOCH).ok()?.as_nanos();
        lines.push(format!("{name} {} {t}", m.len()));
    }
    lines.sort();
    (!lines.is_empty()).then(|| lines.join("\n"))
}

pub fn clean_shutdown_marker(sms: &SmsPaths, avd: &str) -> PathBuf {
    sms.run().join(format!("{avd}.clean_shutdown"))
}

pub fn avd_dir(avd: &str) -> Result<PathBuf> {
    Ok(paths::avd_home()?.join(format!("{avd}.avd")))
}

pub fn avd_exists(avd: &str) -> bool {
    avd_dir(avd).map(|d| d.join("config.ini").exists()).unwrap_or(false)
}

/// Finds the running emulator for this AVD and returns an `Adb` bound to it.
pub fn find_running(sdk: &AndroidSdk, avd: &str) -> Option<Adb> {
    let list = adb::devices(&sdk.adb()).ok()?;
    list.into_iter()
        .filter(|d| d.serial.starts_with("emulator-") && d.state == "device")
        .map(|d| Adb::new(sdk.adb(), d.serial))
        .find(|a| a.avd_name().as_deref() == Some(avd))
}

/// Starts the emulator in the background (it keeps running after `sms` exits) and waits for boot.
pub fn start(sdk: &AndroidSdk, sms: &SmsPaths, opts: &StartOptions) -> Result<Adb> {
    if !avd_exists(&opts.avd) {
        bail!("virtual device '{}' not found. Run `sms setup` first.", opts.avd);
    }
    if let Some(adb) = find_running(sdk, &opts.avd) {
        return Ok(adb);
    }
    sms.ensure()?;
    // Make sure the adb server is up before the emulator registers with it.
    let _ = Command::new(sdk.adb()).arg("start-server").output();

    let marker = clean_shutdown_marker(sms, &opts.avd);
    // Fast start only if the disk is exactly as the last clean stop left it.
    let saved = std::fs::read_to_string(&marker).ok();
    let use_snapshot = saved.is_some() && saved == disk_state(&opts.avd) && !opts.wipe && !opts.cold;
    // Must be gone before launch, so a crash can never lead to an old snapshot.
    if marker.exists() {
        std::fs::remove_file(&marker).with_context(|| format!("removing {}", marker.display()))?;
    }

    let log_path = sms.logs().join("emulator.log");
    let log = File::create(&log_path).with_context(|| format!("creating {}", log_path.display()))?;
    let mut cmd = Command::new(sdk.emulator());
    // -writable-system is required every launch: it loads the Seeker identity + privileged Seed Vault.
    cmd.args(["-avd", &opts.avd, "-writable-system", "-gpu", &opts.gpu, "-no-boot-anim"]);
    if use_snapshot {
        cmd.args(["-snapshot", SNAPSHOT, "-no-snapshot-save"]);
    } else {
        cmd.arg("-no-snapshot");
    }
    if opts.headless {
        cmd.arg("-no-window");
    }
    if opts.wipe {
        cmd.arg("-wipe-data");
    }
    cmd.stdin(Stdio::null())
        .stdout(log.try_clone()?)
        .stderr(log)
        // Own process group, so Ctrl-C in the terminal doesn't kill the emulator.
        .process_group(0);
    let child = cmd.spawn().context("starting the emulator")?;
    std::fs::write(sms.run().join("emulator.pid"), child.id().to_string())?;

    let adb = util::wait_for(Duration::from_secs(120), Duration::from_secs(2), || find_running(sdk, &opts.avd))
        .with_context(|| format!("emulator did not come online; see {}", log_path.display()))?;
    adb.wait_boot(BOOT_TIMEOUT)?;
    Ok(adb)
}

/// Stops a running emulator (`adb emu kill`) and waits for it to disappear.
pub fn stop(sdk: &AndroidSdk, sms: &SmsPaths, avd: &str) -> Result<bool> {
    let Some(adb) = find_running(sdk, avd) else {
        return Ok(false);
    };
    let _ = std::fs::remove_file(clean_shutdown_marker(sms, avd));
    let _ = adb.run(&["shell", "sync"]);
    // The emulator answers "OK" only once the snapshot is completely written.
    let saved = adb.run(&["emu", "avd", "snapshot", "save", SNAPSHOT]).is_ok_and(|out| out.trim_end().ends_with("OK"));
    adb.run(&["emu", "kill"])?;
    util::wait_for(Duration::from_secs(180), Duration::from_secs(1), || find_running(sdk, avd).is_none().then_some(()))
        .context("emulator did not stop within 3 minutes")?;
    let _ = std::fs::remove_file(sms.run().join("emulator.pid"));
    // Without this file the next start is a normal boot, which is always safe.
    if saved && let Some(state) = disk_state(avd) {
        let _ = std::fs::write(clean_shutdown_marker(sms, avd), state);
    }
    Ok(true)
}

/// Writes the Seeker hardware profile into the AVD's `config.ini` (adds or replaces keys).
pub fn apply_hardware_profile(avd: &str) -> Result<()> {
    set_avd_config(avd, &profile::hardware_settings())
}

/// Sets keys in the AVD's `config.ini` (adds or replaces).
pub fn set_avd_config(avd: &str, settings: &[(&str, &str)]) -> Result<()> {
    let cfg = avd_dir(avd)?.join("config.ini");
    let text = std::fs::read_to_string(&cfg).with_context(|| format!("reading {}", cfg.display()))?;
    std::fs::write(&cfg, update_config_lines(&text, settings))?;
    Ok(())
}

pub(crate) fn update_config_lines(text: &str, settings: &[(&str, &str)]) -> String {
    let mut lines: Vec<String> = text.lines().map(str::to_string).collect();
    for &(key, value) in settings {
        let new_line = format!("{key}={value}");
        match lines.iter_mut().find(|l| l.split_once('=').map(|(k, _)| k.trim()) == Some(key)) {
            Some(line) => *line = new_line,
            None => lines.push(new_line),
        }
    }
    lines.join("\n") + "\n"
}

/// Reads one key from the AVD's `config.ini`.
pub fn avd_config_value(avd: &str, key: &str) -> Option<String> {
    let text = std::fs::read_to_string(avd_dir(avd).ok()?.join("config.ini")).ok()?;
    parse_config_value(&text, key)
}

pub(crate) fn parse_config_value(text: &str, key: &str) -> Option<String> {
    text.lines()
        .filter_map(|l| l.split_once('='))
        .find(|(k, _)| k.trim() == key)
        .map(|(_, v)| v.trim().to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn updates_and_appends_config_lines() {
        let input = "# comment\nhw.lcd.width = 1080\nhw.ramSize=2048\n";
        let updated = update_config_lines(input, &[("hw.lcd.width", "1200"), ("hw.gpu.mode", "host")]);
        assert_eq!(parse_config_value(&updated, "hw.lcd.width").as_deref(), Some("1200"));
        assert_eq!(parse_config_value(&updated, "hw.ramSize").as_deref(), Some("2048"));
        assert_eq!(parse_config_value(&updated, "hw.gpu.mode").as_deref(), Some("host"));
        assert!(updated.starts_with("# comment\n"));
    }

    #[test]
    fn clean_shutdown_marker_path_lives_in_run_dir() {
        let sms = SmsPaths { home: PathBuf::from("/tmp/sms-test") };
        assert_eq!(clean_shutdown_marker(&sms, "Seeker"), PathBuf::from("/tmp/sms-test/run/Seeker.clean_shutdown"));
    }
}
