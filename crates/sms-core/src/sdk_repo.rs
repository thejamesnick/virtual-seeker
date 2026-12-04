//! Direct Android SDK package downloader and AVD creator (no Java / `sdkmanager` / `avdmanager`
//! required — decision D4).

use std::path::{Path, PathBuf};
use std::process::Command;

use anyhow::{Context, Result};

use crate::{AndroidSdk, SmsPaths, profile, util};

pub const REPO_XML_URL: &str = "https://dl.google.com/android/repository/repository2-3.xml";
pub const REPO_BASE_URL: &str = "https://dl.google.com/android/repository/";

pub const SYSIMG_XML_URL: &str = "https://dl.google.com/android/repository/sys-img/google_apis/sys-img2-3.xml";
pub const SYSIMG_BASE_URL: &str = "https://dl.google.com/android/repository/sys-img/google_apis/";

/// Standard Google license hashes written after the user accepts the Android SDK License Agreement.
pub const ANDROID_SDK_LICENSE_HASH: &str = "24333f8a63b6825ea9c5514f83c2829b004d1fee";
pub const ANDROID_SDK_ARM_DBT_LICENSE_HASH: &str = "859f317696f67ef3d7f30a50a5560e7834b43903";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ArchiveRef {
    pub url: String,
    pub checksum: Option<String>,
    pub host_os: Option<String>,
    pub host_arch: Option<String>,
}

pub fn host_os() -> &'static str {
    if cfg!(target_os = "macos") { "macosx" } else { "linux" }
}

pub fn host_arch() -> &'static str {
    if cfg!(target_arch = "aarch64") { "aarch64" } else { "x64" }
}

/// Writes Google's SDK license acceptance files directly (only called after user confirmation).
pub fn write_licenses(sdk: &AndroidSdk) -> Result<()> {
    let dir = sdk.root.join("licenses");
    std::fs::create_dir_all(&dir)?;
    std::fs::write(dir.join("android-sdk-license"), format!("\n{ANDROID_SDK_LICENSE_HASH}\n"))?;
    std::fs::write(dir.join("android-sdk-arm-dbt-license"), format!("\n{ANDROID_SDK_ARM_DBT_LICENSE_HASH}\n"))?;
    Ok(())
}

/// Downloads and installs any missing SDK packages directly from Google's XML repositories.
pub fn install_missing(sdk: &AndroidSdk, sms: &SmsPaths, packages: &[String], log: &mut dyn FnMut(&str)) -> Result<()> {
    if packages.is_empty() {
        return Ok(());
    }
    let repo_pkgs: Vec<&String> = packages.iter().filter(|p| !p.starts_with("system-images;")).collect();
    let sysimg_pkgs: Vec<&String> = packages.iter().filter(|p| p.starts_with("system-images;")).collect();

    if !repo_pkgs.is_empty() {
        log("Fetching Android SDK package index");
        let xml = util::run_text(Command::new("curl").args(["-fsSL", REPO_XML_URL])).context("fetching repository2-3.xml")?;
        for pkg in repo_pkgs {
            let archive = find_archive(&xml, pkg, host_os(), host_arch(), REPO_BASE_URL)
                .with_context(|| format!("could not find '{pkg}' for {}/{} in repository2-3.xml", host_os(), host_arch()))?;
            install_archive(sdk, sms, pkg, &archive, log)?;
        }
    }

    if !sysimg_pkgs.is_empty() {
        log("Fetching Android system image index");
        let xml = util::run_text(Command::new("curl").args(["-fsSL", SYSIMG_XML_URL])).context("fetching sys-img2-3.xml")?;
        for pkg in sysimg_pkgs {
            let archive = find_archive(&xml, pkg, host_os(), host_arch(), SYSIMG_BASE_URL)
                .with_context(|| format!("could not find '{pkg}' in sys-img2-3.xml"))?;
            install_archive(sdk, sms, pkg, &archive, log)?;
        }
    }
    Ok(())
}

fn install_archive(sdk: &AndroidSdk, sms: &SmsPaths, pkg: &str, archive: &ArchiveRef, log: &mut dyn FnMut(&str)) -> Result<()> {
    let file_name = archive.url.rsplit('/').next().unwrap_or("package.zip");
    let zip = sms.home.join("downloads").join(file_name);
    if !zip.is_file() {
        log(&format!("Downloading {pkg} ({file_name})"));
        util::download(&archive.url, &zip)?;
    } else {
        log(&format!("Using cached {file_name} for {pkg}"));
    }
    let expected = archive.checksum.as_deref().with_context(|| format!("Google's index has no checksum for {file_name}"))?;
    util::verify(&zip, 1, expected).with_context(|| format!("checking {file_name}; run `sms setup` again"))?;

    let unpack = sms.home.join("downloads").join(format!("unpack-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&unpack);
    std::fs::create_dir_all(&unpack)?;
    log(&format!("Installing {pkg}"));
    util::run(Command::new("unzip").arg("-q").arg(&zip).arg("-d").arg(&unpack))
        .with_context(|| format!("unzipping {file_name}"))?;

    let source_dir = single_subdir(&unpack).unwrap_or_else(|| unpack.clone());
    let dest = sdk.package_dir(pkg);
    if dest.exists() {
        std::fs::remove_dir_all(&dest)?;
    }
    if let Some(parent) = dest.parent() {
        std::fs::create_dir_all(parent)?;
    }
    std::fs::rename(&source_dir, &dest)
        .with_context(|| format!("moving {} to {}", source_dir.display(), dest.display()))?;
    let _ = std::fs::remove_dir_all(&unpack);

    // Ensure `package.xml` exists so `sdk.has_package()` and standard Android tools recognize it.
    let pkg_xml = dest.join("package.xml");
    if !pkg_xml.exists() {
        std::fs::write(&pkg_xml, minimal_package_xml(pkg))?;
    }
    Ok(())
}

fn single_subdir(dir: &Path) -> Option<PathBuf> {
    let entries: Vec<_> = std::fs::read_dir(dir).ok()?.filter_map(|e| e.ok()).collect();
    if entries.len() == 1 && entries[0].path().is_dir() {
        Some(entries[0].path())
    } else {
        None
    }
}

fn minimal_package_xml(pkg: &str) -> String {
    format!(
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n\
         <ns2:repository xmlns:ns2=\"http://schemas.android.com/repository/android/common/02\">\n\
           <localPackage path=\"{pkg}\" obsolete=\"false\">\n\
             <revision><major>1</major></revision>\n\
             <display-name>{pkg}</display-name>\n\
           </localPackage>\n\
         </ns2:repository>\n"
    )
}

/// Parses Google's repository XML and picks the stable-channel archive matching `(os, arch)`.
pub fn find_archive(xml: &str, package_path: &str, os: &str, arch: &str, base_url: &str) -> Option<ArchiveRef> {
    let mut best: Option<(u8, ArchiveRef)> = None;
    let mut rest = xml;
    while let Some(start) = rest.find("<remotePackage ") {
        let after_start = &rest[start..];
        let Some(end) = after_start.find("</remotePackage>") else { break };
        let block = &after_start[..end];
        rest = &after_start[end + "</remotePackage>".len()..];

        let tag_end = block.find('>')?;
        let attrs = &block[..tag_end];
        if xml_attr(attrs, "path").as_deref() != Some(package_path) {
            continue;
        }
        if xml_attr(attrs, "obsolete").as_deref() == Some("true") {
            continue;
        }
        // If channelRef is present, require stable channel ("channel-0").
        if let Some(ch_start) = block.find("<channelRef ") {
            let ch_end = block[ch_start..].find('>').unwrap_or(0);
            if xml_attr(&block[ch_start..ch_start + ch_end], "ref").as_deref() != Some("channel-0") {
                continue;
            }
        }

        for archive_block in iter_elements(block, "archive") {
            let h_os = element_text(archive_block, "host-os");
            let h_arch = element_text(archive_block, "host-arch");
            if let Some(ref req_os) = h_os
                && req_os != os
            {
                continue;
            }
            if let Some(ref req_arch) = h_arch
                && req_arch != arch
            {
                continue;
            }
            let Some(complete) = iter_elements(archive_block, "complete").next() else { continue };
            let Some(rel_url) = element_text(complete, "url") else { continue };
            let checksum = element_text(complete, "checksum");
            let url = if rel_url.starts_with("http://") || rel_url.starts_with("https://") {
                rel_url
            } else {
                format!("{base_url}{rel_url}")
            };
            let score = match (h_os.is_some(), h_arch.is_some()) {
                (true, true) => 3,
                (true, false) => 2,
                (false, false) => 1,
                (false, true) => 2,
            };
            if best.as_ref().is_none_or(|(s, _)| score > *s) {
                best = Some((score, ArchiveRef { url, checksum, host_os: h_os, host_arch: h_arch }));
            }
        }
    }
    best.map(|(_, a)| a)
}

fn xml_attr(attrs: &str, name: &str) -> Option<String> {
    let needle = format!("{name}=\"");
    let pos = attrs.find(&needle)?;
    let val = &attrs[pos + needle.len()..];
    let end = val.find('"')?;
    Some(val[..end].to_string())
}

fn iter_elements<'a>(xml: &'a str, tag: &'a str) -> impl Iterator<Item = &'a str> {
    let open = format!("<{tag}>");
    let open_space = format!("<{tag} ");
    let close = format!("</{tag}>");
    let mut pos = 0;
    std::iter::from_fn(move || {
        let slice = &xml[pos..];
        let idx = match (slice.find(&open), slice.find(&open_space)) {
            (Some(a), Some(b)) => a.min(b),
            (Some(a), None) => a,
            (None, Some(b)) => b,
            (None, None) => return None,
        };
        let after_open = &slice[idx..];
        let gt = after_open.find('>')?;
        let end = after_open[gt + 1..].find(&close)?;
        let inner = &after_open[gt + 1..gt + 1 + end];
        pos += idx + gt + 1 + end + close.len();
        Some(inner)
    })
}

fn element_text(xml: &str, tag: &str) -> Option<String> {
    iter_elements(xml, tag).next().map(|s| s.trim().to_string()).filter(|s| !s.is_empty())
}

/// Creates an AVD directly on disk (no `avdmanager` / Java needed).
pub fn create_avd_direct(avd_home: &Path, avd: &str) -> Result<()> {
    let avd_dir = avd_home.join(format!("{avd}.avd"));
    if avd_dir.exists() {
        std::fs::remove_dir_all(&avd_dir).with_context(|| format!("removing old {}", avd_dir.display()))?;
    }
    std::fs::create_dir_all(&avd_dir).with_context(|| format!("creating {}", avd_dir.display()))?;

    let abi = super::sdk::host_abi();
    let cpu_arch = if abi == "arm64-v8a" { "arm64" } else { "x86_64" };
    let sysdir = format!("system-images/android-{}/google_apis/{abi}/", profile::API_LEVEL);

    let ini = format!(
        "avd.ini.encoding=UTF-8\n\
         path={}\n\
         path.rel=avd/{avd}.avd\n\
         target=android-{}\n",
        avd_dir.display(),
        profile::API_LEVEL
    );
    std::fs::write(avd_home.join(format!("{avd}.ini")), ini)?;

    let base_config = format!(
        "PlayStore.enabled=no\n\
         abi.type={abi}\n\
         avd.id=<build>\n\
         avd.ini.encoding=UTF-8\n\
         avd.name=<build>\n\
         disk.cachePartition=yes\n\
         disk.cachePartition.size=66MB\n\
         disk.dataPartition.size=16G\n\
         fastboot.forceColdBoot=no\n\
         fastboot.forceFastBoot=yes\n\
         hw.accelerometer=yes\n\
         hw.audioInput=yes\n\
         hw.audioOutput=yes\n\
         hw.battery=yes\n\
         hw.camera.back=emulated\n\
         hw.camera.front=emulated\n\
         hw.cpu.arch={cpu_arch}\n\
         hw.cpu.ncore=4\n\
         hw.dPad=yes\n\
         hw.gps=yes\n\
         hw.gpu.enabled=yes\n\
         hw.gpu.mode=host\n\
         hw.initialOrientation=portrait\n\
         hw.keyboard=yes\n\
         hw.lcd.density=480\n\
         hw.lcd.height=2670\n\
         hw.lcd.width=1200\n\
         hw.mainKeys=no\n\
         hw.ramSize=4096\n\
         hw.screen=multi-touch\n\
         hw.sdCard=yes\n\
         hw.sensors.orientation=yes\n\
         hw.sensors.proximity=yes\n\
         hw.useext4=yes\n\
         image.sysdir.1={sysdir}\n\
         runtime.network.latency=none\n\
         runtime.network.speed=full\n\
         sdcard.size=512 MB\n\
         showDeviceFrame=yes\n\
         tag.display=Google APIs\n\
         tag.id=google_apis\n\
         target=android-{}\n\
         vm.heapSize=512\n",
        profile::API_LEVEL
    );
    std::fs::write(avd_dir.join("config.ini"), base_config)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_REPO_XML: &str = r#"
    <sdk-repository>
      <remotePackage path="emulator" obsolete="true">
        <channelRef ref="channel-0"/>
        <archives><archive><host-os>macosx</host-os><host-arch>aarch64</host-arch>
          <complete><checksum>old</checksum><url>emulator-old.zip</url></complete>
        </archive></archives>
      </remotePackage>
      <remotePackage path="emulator">
        <channelRef ref="channel-2"/>
        <archives><archive><host-os>macosx</host-os><host-arch>aarch64</host-arch>
          <complete><checksum>canary</checksum><url>emulator-canary.zip</url></complete>
        </archive></archives>
      </remotePackage>
      <remotePackage path="emulator">
        <channelRef ref="channel-0"/>
        <archives>
          <archive><host-os>linux</host-os><host-arch>x64</host-arch>
            <complete><checksum>lin1</checksum><url>emulator-linux_x64.zip</url></complete>
          </archive>
          <archive><host-os>macosx</host-os><host-arch>x64</host-arch>
            <complete><checksum>macx</checksum><url>emulator-darwin_x64.zip</url></complete>
          </archive>
          <archive><host-os>macosx</host-os><host-arch>aarch64</host-arch>
            <complete><checksum>maca</checksum><url>emulator-darwin_aarch64.zip</url></complete>
          </archive>
        </archives>
      </remotePackage>
      <remotePackage path="platform-tools">
        <channelRef ref="channel-0"/>
        <archives>
          <archive><host-os>macosx</host-os>
            <complete><checksum>ptmac</checksum><url>platform-tools-darwin.zip</url></complete>
          </archive>
          <archive><host-os>linux</host-os>
            <complete><checksum>ptlin</checksum><url>platform-tools-linux.zip</url></complete>
          </archive>
        </archives>
      </remotePackage>
      <remotePackage path="platforms;android-36">
        <channelRef ref="channel-0"/>
        <archives>
          <archive>
            <complete><checksum>p36</checksum><url>platform-36_r02.zip</url></complete>
          </archive>
        </archives>
      </remotePackage>
    </sdk-repository>"#;

    #[test]
    fn resolves_platform_specific_and_universal_archives() {
        let emu_mac = find_archive(SAMPLE_REPO_XML, "emulator", "macosx", "aarch64", REPO_BASE_URL).unwrap();
        assert_eq!(emu_mac.url, format!("{REPO_BASE_URL}emulator-darwin_aarch64.zip"));
        assert_eq!(emu_mac.checksum.as_deref(), Some("maca"));

        let emu_lin = find_archive(SAMPLE_REPO_XML, "emulator", "linux", "x64", REPO_BASE_URL).unwrap();
        assert_eq!(emu_lin.url, format!("{REPO_BASE_URL}emulator-linux_x64.zip"));

        let pt_mac = find_archive(SAMPLE_REPO_XML, "platform-tools", "macosx", "aarch64", REPO_BASE_URL).unwrap();
        assert_eq!(pt_mac.url, format!("{REPO_BASE_URL}platform-tools-darwin.zip"));

        let plat = find_archive(SAMPLE_REPO_XML, "platforms;android-36", "linux", "x64", REPO_BASE_URL).unwrap();
        assert_eq!(plat.url, format!("{REPO_BASE_URL}platform-36_r02.zip"));
    }

    #[test]
    fn creates_avd_files_directly() {
        let tmp = std::env::temp_dir().join(format!("sms-avd-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&tmp).unwrap();

        create_avd_direct(&tmp, "TestSeeker").unwrap();
        let ini = std::fs::read_to_string(tmp.join("TestSeeker.ini")).unwrap();
        let cfg = std::fs::read_to_string(tmp.join("TestSeeker.avd/config.ini")).unwrap();
        assert!(ini.contains("target=android-36"));
        assert!(cfg.contains("tag.id=google_apis"));
        assert!(cfg.contains("hw.lcd.width=1200"));

        let _ = std::fs::remove_dir_all(&tmp);
    }
}
