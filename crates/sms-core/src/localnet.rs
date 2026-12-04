//! Local Solana network via Surfpool (decision: local by default, devnet is rate-limited).

use std::fs::File;
use std::os::unix::process::CommandExt;
use std::path::PathBuf;
use std::process::{Command, Stdio};
use std::time::Duration;

use anyhow::{Context, Result};
use serde_json::json;

use crate::{SmsPaths, paths, tx, util};

pub const RPC_PORT: u16 = 8899;
pub const WS_PORT: u16 = 8900;

/// Primary account (`m/44'/501'/0'`) of the public `SMS-test-seed`.
pub const TEST_WALLET_ADDRESS: &str = "GjJyeC1r2RgkuoCWMyPYkCWSGSGLcz266EaAkLA27AhL";
/// Real Seeker Genesis Token (SGT) Token-2022 group/metadata address.
pub const SGT_GROUP_ADDRESS: &str = "GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te";
/// Authority of every real SGT mint.
pub const SGT_AUTHORITY: &str = "GT2zuHVaZQYZSyQMgJPLzvkmyztfyXg2NJunqFp4p3A4";
pub const TOKEN_2022_PROGRAM: &str = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb";
pub const ALLDOMAINS_PROGRAM: &str = "ALTNSZ46uaAUU7XUV6awvdorLGqAsPwa9shm7h4uP2FK";
pub const MOCK_SKR_DOMAIN: &str = "sms-test.skr";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SeekerPerks {
    pub owner: String,
    pub sgt_mint: String,
    pub skr_domain: String,
    pub skr_account: String,
}

pub fn mock_sgt_mint_address() -> String {
    let mut bytes = [0u8; 32];
    bytes[..12].copy_from_slice(b"sms-sgt-mint");
    bytes[31] = 1;
    tx::base58_encode(&bytes)
}

pub fn mock_skr_account_address() -> String {
    let mut bytes = [0u8; 32];
    bytes[..14].copy_from_slice(b"sms-skr-domain");
    bytes[31] = 1;
    tx::base58_encode(&bytes)
}

pub fn rpc_url() -> String {
    format!("http://127.0.0.1:{RPC_PORT}")
}

/// Finds `surfpool` on PATH or in `~/.local/bin`.
pub fn find_surfpool() -> Option<PathBuf> {
    util::which("surfpool").or_else(|| {
        let p = paths::user_home().ok()?.join(".local/bin/surfpool");
        util::is_executable(&p).then_some(p)
    })
}

pub fn is_running() -> bool {
    util::tcp_port_open(RPC_PORT)
}

/// Starts `surfpool start --offline --no-tui` in the background. Returns false if something already
/// listens on the RPC port (we reuse it).
pub fn start(sms: &SmsPaths) -> Result<bool> {
    if is_running() {
        return Ok(false);
    }
    let surfpool = find_surfpool().context("surfpool not found. Install it (see docs/05-dev-setup.md) or run without --localnet")?;
    sms.ensure()?;
    let log_path = sms.logs().join("surfpool.log");
    let log = File::create(&log_path)?;
    let child = Command::new(surfpool)
        .args(["start", "--offline", "--no-tui"])
        .current_dir(sms.run())
        .stdin(Stdio::null())
        .stdout(log.try_clone()?)
        .stderr(log)
        .process_group(0)
        .spawn()
        .context("starting surfpool")?;
    std::fs::write(pid_file(sms), child.id().to_string())?;
    util::wait_for(Duration::from_secs(60), Duration::from_millis(500), || is_running().then_some(()))
        .with_context(|| format!("surfpool did not open port {RPC_PORT}; see {}", log_path.display()))?;
    Ok(true)
}

/// Stops the Surfpool that `sms` started (by pid file). Returns false if there was none.
pub fn stop(sms: &SmsPaths) -> Result<bool> {
    let pid_path = pid_file(sms);
    let Ok(pid) = std::fs::read_to_string(&pid_path) else {
        return Ok(false);
    };
    let _ = Command::new("kill").arg(pid.trim()).status();
    let _ = std::fs::remove_file(&pid_path);
    util::wait_for(Duration::from_secs(15), Duration::from_millis(500), || (!is_running()).then_some(()));
    Ok(true)
}

fn pid_file(sms: &SmsPaths) -> PathBuf {
    sms.run().join("surfpool.pid")
}

/// Provisions a mock Seeker Genesis Token (Token-2022) and `.skr` domain record on Surfpool localnet.
pub fn provision_seeker_perks(rpc_url: &str) -> Result<SeekerPerks> {
    let sgt_mint = mock_sgt_mint_address();
    let skr_account = mock_skr_account_address();

    let mint_data = build_mock_sgt_mint_data(&sgt_mint);
    tx::rpc_post(
        rpc_url,
        "surfnet_setAccount",
        json!([
            sgt_mint,
            {
                "lamports": 10_000_000u64,
                "data": hex_encode(&mint_data),
                "owner": TOKEN_2022_PROGRAM,
                "executable": false
            }
        ]),
    )?;

    tx::rpc_post(
        rpc_url,
        "surfnet_setTokenAccount",
        json!([
            TEST_WALLET_ADDRESS,
            sgt_mint,
            { "amount": 1u64, "state": "initialized" },
            TOKEN_2022_PROGRAM
        ]),
    )?;

    let mut skr_data = Vec::new();
    skr_data.extend_from_slice(b"SKR1");
    skr_data.extend_from_slice(&base58_decode_32(TEST_WALLET_ADDRESS));
    skr_data.extend_from_slice(MOCK_SKR_DOMAIN.as_bytes());
    tx::rpc_post(
        rpc_url,
        "surfnet_setAccount",
        json!([
            skr_account,
            {
                "lamports": 5_000_000u64,
                "data": hex_encode(&skr_data),
                "owner": ALLDOMAINS_PROGRAM,
                "executable": false
            }
        ]),
    )?;

    Ok(SeekerPerks {
        owner: TEST_WALLET_ADDRESS.to_string(),
        sgt_mint,
        skr_domain: MOCK_SKR_DOMAIN.to_string(),
        skr_account,
    })
}

/// Same layout as a real SGT mint on mainnet (450 bytes), so the official
/// `@solana-mobile/skr-genesis-token` check accepts it.
fn build_mock_sgt_mint_data(mint_addr: &str) -> Vec<u8> {
    let group = base58_decode_32(SGT_GROUP_ADDRESS);
    let authority = base58_decode_32(SGT_AUTHORITY);
    let mint = base58_decode_32(mint_addr);
    let mut data = vec![0u8; 166];
    // mint_authority = Some(authority)
    data[0..4].copy_from_slice(&1u32.to_le_bytes());
    data[4..36].copy_from_slice(&authority);
    // supply = 1, decimals = 0, is_initialized = 1
    data[36..44].copy_from_slice(&1u64.to_le_bytes());
    data[45] = 1;
    // freeze_authority = Some(authority)
    data[46..50].copy_from_slice(&1u32.to_le_bytes());
    data[50..82].copy_from_slice(&authority);
    // AccountType::Mint
    data[165] = 1;

    // Token-2022 extensions: type (u16), length (u16), value.
    let mut extension = |kind: u16, parts: &[&[u8]]| {
        let value = parts.concat();
        data.extend_from_slice(&kind.to_le_bytes());
        data.extend_from_slice(&(value.len() as u16).to_le_bytes());
        data.extend_from_slice(&value);
    };
    extension(18, &[&authority, &group]); // MetadataPointer
    extension(12, &[&authority]); // PermanentDelegate
    extension(3, &[&authority]); // MintCloseAuthority
    extension(22, &[&authority, &mint]); // GroupMemberPointer
    extension(23, &[&mint, &group, &1u64.to_le_bytes()]); // TokenGroupMember
    data
}

fn base58_decode_32(input: &str) -> [u8; 32] {
    const ALPHABET: &[u8] = b"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    let mut out = [0u8; 32];
    for c in input.bytes() {
        let digit = ALPHABET.iter().position(|&x| x == c).unwrap_or(0) as u32;
        let mut carry = digit;
        for byte in out.iter_mut().rev() {
            carry += (*byte as u32) * 58;
            *byte = (carry & 0xff) as u8;
            carry >>= 8;
        }
    }
    out
}

/// Surfpool's `surfnet_setAccount` takes account data as hex.
fn hex_encode(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn builds_token_2022_sgt_mint_layout() {
        let mint = mock_sgt_mint_address();
        let data = build_mock_sgt_mint_data(&mint);
        assert_eq!(data[45], 1); // initialized
        assert_eq!(data[165], 1); // AccountType::Mint
        assert_eq!(data.len(), 450); // same as a real SGT
        // Walk the extensions the way a wallet does.
        let (mut at, mut found) = (166, Vec::new());
        while at + 4 <= data.len() {
            let kind = u16::from_le_bytes([data[at], data[at + 1]]);
            let len = u16::from_le_bytes([data[at + 2], data[at + 3]]) as usize;
            let value = &data[at + 4..at + 4 + len];
            if kind == 18 || kind == 23 {
                assert_eq!(&value[32..64], &base58_decode_32(SGT_GROUP_ADDRESS));
            }
            found.push((kind, len));
            at += 4 + len;
        }
        assert_eq!(found, [(18, 64), (12, 32), (3, 32), (22, 64), (23, 72)]);
    }

    #[test]
    fn encodes_hex() {
        assert_eq!(hex_encode(&[]), "");
        assert_eq!(hex_encode(&[0, 10, 255]), "000aff");
    }
}
