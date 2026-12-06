//! Local tokenized `127.0.0.1` TCP JSON-RPC 2.0 MCP Server written in pure Rust/Tokio.
//! Used by PRoot Linux Mini AI CLIs (Claude Code, Codex, Gemini/Antigravity CLI via `/usr/local/bin/hf-mcp`)
//! to invoke HypeFrame's ~75 video-editing tools directly inside the Android app.

use hypeframe_agent::{all_video_tools, ToolDispatcher};
use hypeframe_config::{AppError, AppResult};
use rand::Rng;
use serde::{Deserialize, Serialize};
use std::sync::Arc;
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::oneshot;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LocalMcpInfo {
    pub host: String,
    pub port: u16,
    pub token: String,
    pub running: bool,
}

pub struct LocalMcpServer {
    pub info: LocalMcpInfo,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

impl LocalMcpServer {
    /// Starts the tokenized MCP TCP server bound strictly to `127.0.0.1:0` (ephemeral loopback port).
    pub async fn start(dispatcher: Arc<ToolDispatcher>) -> AppResult<Self> {
        let listener = TcpListener::bind("127.0.0.1:0")
            .await
            .map_err(|e| AppError::Io(format!("Gagal bind MCP server lokal: {e}")))?;
        let port = listener
            .local_addr()
            .map_err(|e| AppError::Io(e.to_string()))?
            .port();
        let token = generate_hex_token(24);
        let expected_token = token.clone();
        let (tx, mut rx) = oneshot::channel::<()>();

        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut rx => break,
                    accepted = listener.accept() => {
                        if let Ok((stream, _)) = accepted {
                            let disp = dispatcher.clone();
                            let tok = expected_token.clone();
                            tokio::spawn(async move {
                                let _ = handle_client(stream, disp, &tok).await;
                            });
                        }
                    }
                }
            }
        });

        Ok(Self {
            info: LocalMcpInfo {
                host: "127.0.0.1".to_string(),
                port,
                token,
                running: true,
            },
            shutdown_tx: Some(tx),
        })
    }

    pub fn stop(&mut self) {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
        self.info.running = false;
    }
}

impl Drop for LocalMcpServer {
    fn drop(&mut self) {
        self.stop();
    }
}

async fn handle_client(
    stream: TcpStream,
    dispatcher: Arc<ToolDispatcher>,
    expected_token: &str,
) -> std::io::Result<()> {
    let (reader, mut writer) = stream.into_split();
    let mut lines = BufReader::new(reader).lines();

    // First line MUST be `AUTH <token>` to prevent unauthorized local processes from calling tools.
    let first = match lines.next_line().await? {
        Some(l) => l,
        None => return Ok(()),
    };
    if first.trim() != format!("AUTH {expected_token}") {
        writer
            .write_all(b"{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32001,\"message\":\"Unauthorized MCP token\"}}\n")
            .await?;
        return Ok(());
    }

    while let Some(line) = lines.next_line().await? {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let req: serde_json::Value = match serde_json::from_str(trimmed) {
            Ok(v) => v,
            Err(_) => {
                writer
                    .write_all(b"{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32700,\"message\":\"Parse error\"}}\n")
                    .await?;
                continue;
            }
        };
        let id = req.get("id").cloned().unwrap_or(serde_json::Value::Null);
        let method = req.get("method").and_then(|v| v.as_str()).unwrap_or("");
        let params = req.get("params").cloned().unwrap_or(serde_json::json!({}));

        let resp = match method {
            "initialize" => serde_json::json!({
                "jsonrpc": "2.0",
                "id": id,
                "result": {
                    "protocolVersion": "2024-11-05",
                    "serverInfo": { "name": "codereel-mcp", "version": "1.0.0" },
                    "capabilities": { "tools": {} }
                }
            }),
            "notifications/initialized" => continue,
            "tools/list" => {
                let tools: Vec<_> = all_video_tools()
                    .into_iter()
                    .map(|t| {
                        serde_json::json!({
                            "name": t.name,
                            "description": t.description,
                            "inputSchema": t.parameters
                        })
                    })
                    .collect();
                serde_json::json!({
                    "jsonrpc": "2.0",
                    "id": id,
                    "result": { "tools": tools }
                })
            }
            "tools/call" => {
                let name = params.get("name").and_then(|v| v.as_str()).unwrap_or("");
                let args = params.get("arguments").cloned().unwrap_or(serde_json::json!({}));
                let outcome = dispatcher.execute_tool(name, &args, true).await;
                let text = serde_json::to_string_pretty(&outcome.result_json).unwrap_or_default();
                serde_json::json!({
                    "jsonrpc": "2.0",
                    "id": id,
                    "result": {
                        "isError": !outcome.ok,
                        "content": [{ "type": "text", "text": text }]
                    }
                })
            }
            _ => serde_json::json!({
                "jsonrpc": "2.0",
                "id": id,
                "error": { "code": -32601, "message": format!("Method not found: {method}") }
            }),
        };

        let mut bytes = serde_json::to_vec(&resp).unwrap_or_default();
        bytes.push(b'\n');
        writer.write_all(&bytes).await?;
        writer.flush().await?;
    }
    Ok(())
}

fn generate_hex_token(bytes_len: usize) -> String {
    let mut rng = rand::thread_rng();
    (0..bytes_len)
        .map(|_| format!("{:02x}", rng.gen::<u8>()))
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use hypeframe_config::{AppConfig, InMemorySecretStore};
    use hypeframe_core::TemplateCatalog;
    use hypeframe_net::{build_http_client, StockMediaClient, WebReachClient};
    use hypeframe_storage::Database;
    use std::sync::RwLock;

    #[tokio::test]
    async fn local_mcp_server_auth_and_tools_roundtrip() {
        let cfg = AppConfig::default();
        let http = build_http_client(&cfg).unwrap();
        let secrets = Arc::new(InMemorySecretStore::new());
        let db = Arc::new(Database::open_in_memory().unwrap());
        let templates = Arc::new(RwLock::new(TemplateCatalog::empty()));
        let stock = Arc::new(StockMediaClient::new(http.clone(), secrets.clone()));
        let reach = Arc::new(WebReachClient::new(http, secrets.clone()));
        let active = Arc::new(RwLock::new(None));
        let disp = Arc::new(ToolDispatcher::new(db, templates, stock, reach, secrets, active));

        let mut srv = LocalMcpServer::start(disp).await.unwrap();
        assert!(srv.info.running);
        assert!(srv.info.port > 0);

        let stream = TcpStream::connect(("127.0.0.1", srv.info.port)).await.unwrap();
        let (r, mut w) = stream.into_split();
        let mut lines = BufReader::new(r).lines();

        w.write_all(format!("AUTH {}\n", srv.info.token).as_bytes()).await.unwrap();
        w.write_all(b"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}\n").await.unwrap();
        w.write_all(b"{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}\n").await.unwrap();
        w.write_all(b"{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"create_project\",\"arguments\":{\"name\":\"Dari MCP\"}}}\n").await.unwrap();
        w.flush().await.unwrap();

        let l1: serde_json::Value = serde_json::from_str(&lines.next_line().await.unwrap().unwrap()).unwrap();
        assert_eq!(l1.pointer("/result/serverInfo/name").unwrap(), "codereel-mcp");

        let l2: serde_json::Value = serde_json::from_str(&lines.next_line().await.unwrap().unwrap()).unwrap();
        assert!(l2.pointer("/result/tools").unwrap().as_array().unwrap().len() >= 70);

        let l3: serde_json::Value = serde_json::from_str(&lines.next_line().await.unwrap().unwrap()).unwrap();
        assert_eq!(l3.pointer("/result/isError").unwrap(), false);

        srv.stop();
    }
}
