//! Transaction inspection (`sms tx`) and Base58 helpers.

use std::process::Command;

use anyhow::{Context, Result, bail};
use serde_json::{Value, json};

const BASE58_ALPHABET: &[u8; 58] = b"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";

pub fn base58_encode(input: &[u8]) -> String {
    if input.is_empty() {
        return String::new();
    }
    let zeros = input.iter().take_while(|&&b| b == 0).count();
    let mut digits: Vec<u8> = Vec::new();
    for &b in input {
        let mut carry = b as u32;
        for d in &mut digits {
            carry += (*d as u32) << 8;
            *d = (carry % 58) as u8;
            carry /= 58;
        }
        while carry > 0 {
            digits.push((carry % 58) as u8);
            carry /= 58;
        }
    }
    let mut out = String::with_capacity(zeros + digits.len());
    for _ in 0..zeros {
        out.push('1');
    }
    for &d in digits.iter().rev() {
        out.push(BASE58_ALPHABET[d as usize] as char);
    }
    out
}

pub fn rpc_post(rpc_url: &str, method: &str, params: Value) -> Result<Value> {
    let body = json!({
        "jsonrpc": "2.0",
        "id": 1,
        "method": method,
        "params": params,
    })
    .to_string();
    let out = Command::new("curl")
        .args(["-fsSL", "-X", "POST", "-H", "Content-Type: application/json", "-d", &body, rpc_url])
        .output()
        .with_context(|| format!("calling {method} on {rpc_url}"))?;
    if !out.status.success() {
        bail!("RPC {method} failed on {rpc_url}: {}", String::from_utf8_lossy(&out.stderr).trim());
    }
    let resp: Value = serde_json::from_slice(&out.stdout).context("parsing RPC JSON response")?;
    if let Some(err) = resp.get("error")
        && !err.is_null()
    {
        bail!("RPC {method} error: {err}");
    }
    Ok(resp)
}

pub fn fetch_transaction(rpc_url: &str, signature: &str) -> Result<Value> {
    let resp = rpc_post(
        rpc_url,
        "getTransaction",
        json!([signature, { "encoding": "jsonParsed", "maxSupportedTransactionVersion": 0, "commitment": "confirmed" }]),
    )?;
    let result = resp.get("result").cloned().unwrap_or(Value::Null);
    if result.is_null() {
        bail!("transaction '{signature}' not found on {rpc_url}");
    }
    Ok(result)
}

pub fn program_name(program_id: &str) -> Option<&'static str> {
    match program_id {
        "11111111111111111111111111111111" => Some("System Program"),
        "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA" => Some("SPL Token"),
        "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb" => Some("Token-2022"),
        "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL" => Some("Associated Token"),
        "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr" | "Memo1UhkJRfHyvLMcVucJwxXeuD728EqVDDwQDxFMNo" => Some("Memo"),
        "ComputeBudget111111111111111111111111111111" => Some("Compute Budget"),
        _ => None,
    }
}

pub fn format_transaction(tx: &Value, signature: &str) -> String {
    let mut lines = Vec::new();
    let slot = tx.get("slot").and_then(|v| v.as_u64()).map(|s| s.to_string()).unwrap_or_else(|| "?".into());
    let meta = tx.get("meta");
    let err = meta.and_then(|m| m.get("err")).filter(|e| !e.is_null());
    let status = match err {
        None => "Ok".to_string(),
        Some(e) => format!("Err({e})"),
    };
    let fee = meta.and_then(|m| m.get("fee")).and_then(|v| v.as_u64()).unwrap_or(0);
    let cu = meta.and_then(|m| m.get("computeUnitsConsumed")).and_then(|v| v.as_u64());

    lines.push(format!("Transaction {signature}"));
    lines.push(format!("  status    {status}"));
    lines.push(format!("  slot      {slot}"));
    lines.push(format!("  fee       {} lamports ({:.9} SOL)", fee, fee as f64 / 1_000_000_000.0));
    if let Some(units) = cu {
        lines.push(format!("  compute   {units} CU"));
    }

    if let Some(keys) = tx.pointer("/transaction/message/accountKeys").and_then(|v| v.as_array()) {
        let signers: Vec<&str> = keys
            .iter()
            .filter(|k| k.get("signer").and_then(|s| s.as_bool()) == Some(true))
            .filter_map(|k| k.get("pubkey").and_then(|p| p.as_str()))
            .collect();
        if !signers.is_empty() {
            lines.push(format!("  signers   {}", signers.join(", ")));
        }
    }

    if let Some(ixs) = tx.pointer("/transaction/message/instructions").and_then(|v| v.as_array()) {
        lines.push(format!("  instructions ({})", ixs.len()));
        for (idx, ix) in ixs.iter().enumerate() {
            let pid = ix.get("programId").and_then(|p| p.as_str()).unwrap_or("unknown");
            let label = program_name(pid).map(|n| format!("{n} ({pid})")).unwrap_or_else(|| pid.to_string());
            let parsed_type = ix.pointer("/parsed/type").and_then(|t| t.as_str());
            if let Some(pt) = parsed_type {
                lines.push(format!("    #{}: {label} · {pt}", idx + 1));
            } else {
                lines.push(format!("    #{}: {label}", idx + 1));
            }
        }
    }

    if let Some(logs) = meta.and_then(|m| m.get("logMessages")).and_then(|v| v.as_array())
        && !logs.is_empty()
    {
        lines.push("  logs".to_string());
        for log in logs {
            if let Some(s) = log.as_str() {
                lines.push(format!("    {s}"));
            }
        }
    }

    lines.join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encodes_base58_including_leading_zeros() {
        assert_eq!(base58_encode(&[0; 32]), "11111111111111111111111111111111");
        assert_eq!(base58_encode(&[0x61]), "2g");
    }

    #[test]
    fn formats_parsed_transaction_summary() {
        let tx = json!({
            "slot": 42,
            "meta": {
                "err": null,
                "fee": 5000,
                "computeUnitsConsumed": 150,
                "logMessages": ["Program 11111111111111111111111111111111 invoke [1]", "Program 11111111111111111111111111111111 success"]
            },
            "transaction": {
                "message": {
                    "accountKeys": [
                        { "pubkey": "GjJyeC1r2RgkuoCWMyPYkCWSGSGLcz266EaAkLA27AhL", "signer": true }
                    ],
                    "instructions": [
                        { "programId": "11111111111111111111111111111111", "parsed": { "type": "transfer" } },
                        { "programId": "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr" }
                    ]
                }
            }
        });
        let text = format_transaction(&tx, "5sig");
        assert!(text.contains("status    Ok"));
        assert!(text.contains("slot      42"));
        assert!(text.contains("compute   150 CU"));
        assert!(text.contains("System Program (11111111111111111111111111111111) · transfer"));
        assert!(text.contains("Memo (MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr)"));
    }
}
