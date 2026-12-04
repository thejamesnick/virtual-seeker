use std::path::PathBuf;

use anyhow::{Context, Result};

/// Where `sms` keeps its own files: `~/.sms` (override with `SMS_HOME`).
///
/// ```text
/// ~/.sms/
///   apks/   downloaded or user-provided APKs (fakewallet, Seed Vault Simulator)
///   logs/   emulator.log, surfpool.log
///   run/    pid files for processes `sms start` launched
///   avd/    the virtual Seeker itself (kept apart from ~/.android/avd, see `use_private_avd_home`)
/// ```
#[derive(Debug, Clone)]
pub struct SmsPaths {
    pub home: PathBuf,
}

impl SmsPaths {
    pub fn new() -> Result<Self> {
        let home = match std::env::var_os("SMS_HOME") {
            Some(p) => PathBuf::from(p),
            None => user_home()?.join(".sms"),
        };
        Ok(Self { home })
    }

    pub fn apks(&self) -> PathBuf {
        self.home.join("apks")
    }
    pub fn logs(&self) -> PathBuf {
        self.home.join("logs")
    }
    pub fn run(&self) -> PathBuf {
        self.home.join("run")
    }
    pub fn avd(&self) -> PathBuf {
        self.home.join("avd")
    }

    pub fn ensure(&self) -> Result<()> {
        for dir in [self.apks(), self.logs(), self.run(), self.avd()] {
            std::fs::create_dir_all(&dir).with_context(|| format!("creating {}", dir.display()))?;
        }
        Ok(())
    }
}

pub fn user_home() -> Result<PathBuf> {
    std::env::var_os("HOME").map(PathBuf::from).context("HOME is not set")
}

/// Where the emulator keeps virtual devices: `ANDROID_AVD_HOME` if set (sms sets it to `~/.sms/avd`),
/// else the shared default `~/.android/avd`.
pub fn avd_home() -> Result<PathBuf> {
    if let Some(p) = std::env::var_os("ANDROID_AVD_HOME") {
        return Ok(PathBuf::from(p));
    }
    Ok(user_home()?.join(".android").join("avd"))
}

/// Keeps the virtual Seeker in `~/.sms/avd` instead of the shared `~/.android/avd`, which Android Studio
/// and other emulator tools manage and clean up (that's how a Seeker got wiped once). Points this
/// process (and the emulator/avdmanager it starts) there via `ANDROID_AVD_HOME`, and moves an existing
/// AVD of that name over from the old place. Respects an `ANDROID_AVD_HOME` the user set themselves.
///
/// Call once at startup, before any threads exist.
pub fn use_private_avd_home(sms: &SmsPaths, avd: &str) -> Result<()> {
    if std::env::var_os("ANDROID_AVD_HOME").is_some() {
        return Ok(());
    }
    let private = sms.avd();
    std::fs::create_dir_all(&private).with_context(|| format!("creating {}", private.display()))?;

    let shared = user_home()?.join(".android").join("avd");
    let (old_dir, old_ini) = (shared.join(format!("{avd}.avd")), shared.join(format!("{avd}.ini")));
    let (new_dir, new_ini) = (private.join(format!("{avd}.avd")), private.join(format!("{avd}.ini")));
    if old_dir.join("config.ini").exists() && !new_dir.exists() {
        std::fs::rename(&old_dir, &new_dir).with_context(|| format!("moving {} to {}", old_dir.display(), new_dir.display()))?;
        let _ = std::fs::remove_file(&old_ini);
    }
    if new_dir.exists() {
        // The .ini next to the .avd folder tells the emulator where the device lives.
        std::fs::write(&new_ini, format!("avd.ini.encoding=UTF-8\npath={}\npath.rel=avd/{avd}.avd\ntarget=android-{}\n",
            new_dir.display(), crate::profile::API_LEVEL))?;
    }
    // SAFETY: called at startup from the main thread, before anything reads the environment concurrently.
    unsafe { std::env::set_var("ANDROID_AVD_HOME", &private) };
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn paths_resolve_under_home() {
        let sms = SmsPaths { home: PathBuf::from("/tmp/sms-unit") };
        assert_eq!(sms.apks(), PathBuf::from("/tmp/sms-unit/apks"));
        assert_eq!(sms.logs(), PathBuf::from("/tmp/sms-unit/logs"));
        assert_eq!(sms.run(), PathBuf::from("/tmp/sms-unit/run"));
        assert_eq!(sms.avd(), PathBuf::from("/tmp/sms-unit/avd"));
    }
}
