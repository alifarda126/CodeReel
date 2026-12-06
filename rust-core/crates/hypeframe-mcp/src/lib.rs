//! Universal Plug-and-Play Rust/Tokio MCP Server for CodeReel.
//!
//! Speaks ALL major MCP transports simultaneously on one single port (default `8765`):
//! 1. **MCP Streamable HTTP (2025-03-26)** — `POST /mcp` (Claude Code, Antigravity, Cursor,
//!    Windsurf, Codex CLI, ChatGPT Developer Mode, VS Code, n8n).
//! 2. **MCP Legacy SSE** — `GET /sse` + `POST /messages` (classic SSE MCP clients).
//! 3. **Health Check** — `GET /health` (quick browser/curl check).
//! 4. **Legacy PRoot TCP** — `AUTH <token>` + newline JSON-RPC 2.0 (PRoot/Termux bridge).
//!
//! Security: Every `/mcp`, `/sse`, `/messages`, and TCP call requires either
//! `Authorization: Bearer <TOKEN>` or `?token=<TOKEN>` (48-char random hex token).
//! Optional `allow_lan = true` binds `0.0.0.0:8765` so laptops on the same Wi-Fi connect wirelessly!

use hypeframe_agent::{all_video_tools, ToolDispatcher};
use hypeframe_config::{AppError, AppResult};
use rand::Rng;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::Arc;
use tokio::io::{AsyncBufReadExt, AsyncReadExt, AsyncWriteExt, BufReader};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::{broadcast, oneshot};

pub const DEFAULT_MCP_PORT: u16 = 8765;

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
    /// Starts the universal MCP server bound to `127.0.0.1` (prefers port `8765`, falls back to ephemeral).
    pub async fn start(dispatcher: Arc<ToolDispatcher>) -> AppResult<Self> {
        Self::start_with_options(dispatcher, false, DEFAULT_MCP_PORT).await
    }

    /// Starts the universal MCP server with optional Wi-Fi LAN access (`0.0.0.0`) and preferred port.
    pub async fn start_with_options(
        dispatcher: Arc<ToolDispatcher>,
        allow_lan: bool,
        preferred_port: u16,
    ) -> AppResult<Self> {
        let bind_host = if allow_lan { "0.0.0.0" } else { "127.0.0.1" };
        let listener = match TcpListener::bind((bind_host, preferred_port)).await {
            Ok(l) => l,
            Err(_) => TcpListener::bind((bind_host, 0))
                .await
                .map_err(|e| AppError::Io(format!("Gagal bind MCP server: {e}")))?,
        };
        let port = listener
            .local_addr()
            .map_err(|e| AppError::Io(e.to_string()))?
            .port();
        let token = generate_hex_token(24);
        let expected_token = token.clone();
        let (tx, mut rx) = oneshot::channel::<()>();
        let (sse_tx, _) = broadcast::channel::<String>(64);

        tokio::spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut rx => break,
                    accepted = listener.accept() => {
                        if let Ok((stream, _)) = accepted {
                            let disp = dispatcher.clone();
                            let tok = expected_token.clone();
                            let bcast = sse_tx.clone();
                            tokio::spawn(async move {
                                let _ = handle_connection(stream, disp, &tok, bcast).await;
                            });
                        }
                    }
                }
            }
        });

        Ok(Self {
            info: LocalMcpInfo {
                host: bind_host.to_string(),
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

async fn handle_connection(
    stream: TcpStream,
    dispatcher: Arc<ToolDispatcher>,
    expected_token: &str,
    sse_tx: broadcast::Sender<String>,
) -> std::io::Result<()> {
    let mut peek_buf = [0u8; 5];
    let n = stream.peek(&mut peek_buf).await?;
    if n >= 4 && &peek_buf[..4] == b"AUTH" {
        handle_raw_tcp_client(stream, dispatcher, expected_token).await
    } else {
        handle_http_client(stream, dispatcher, expected_token, sse_tx).await
    }
}

// ==================== UNIVERSAL STREAMABLE HTTP + SSE MCP ====================

async fn handle_http_client(
    mut stream: TcpStream,
    dispatcher: Arc<ToolDispatcher>,
    expected_token: &str,
    sse_tx: broadcast::Sender<String>,
) -> std::io::Result<()> {
    let mut header_bytes = Vec::with_capacity(2048);
    let mut byte = [0u8; 1];
    while header_bytes.len() < 32 * 1024 {
        let read = stream.read(&mut byte).await?;
        if read == 0 {
            return Ok(());
        }
        header_bytes.push(byte[0]);
        if header_bytes.ends_with(b"\r\n\r\n") {
            break;
        }
    }

    let head_str = String::from_utf8_lossy(&header_bytes);
    let mut lines = head_str.lines();
    let request_line = match lines.next() {
        Some(l) => l,
        None => return Ok(()),
    };
    let mut parts = request_line.split_whitespace();
    let method = parts.next().unwrap_or("GET").to_uppercase();
    let target = parts.next().unwrap_or("/");

    let mut headers = HashMap::new();
    for line in lines {
        if let Some((k, v)) = line.split_once(':') {
            headers.insert(k.trim().to_ascii_lowercase(), v.trim().to_string());
        }
    }

    let content_len: usize = headers
        .get("content-length")
        .and_then(|v| v.parse().ok())
        .unwrap_or(0)
        .min(8 * 1024 * 1024);

    let mut body = vec![0u8; content_len];
    if content_len > 0 {
        stream.read_exact(&mut body).await?;
    }

    let (path, query) = target.split_once('?').unwrap_or((target, ""));

    // CORS preflight — allow any MCP inspector / web client / localhost IDE
    if method == "OPTIONS" {
        return write_http_response(
            &mut stream,
            204,
            "No Content",
            "text/plain",
            b"",
            None,
        )
        .await;
    }

    // Public health endpoint (no secret returned)
    if method == "GET" && (path == "/" || path == "/health") {
        let info = serde_json::json!({
            "ok": true,
            "app": "CodeReel",
            "server": "codereel-mcp",
            "protocol": "2025-03-26",
            "transports": ["POST /mcp", "GET /sse", "POST /messages"],
            "tools_count": all_video_tools().len()
        });
        let raw = serde_json::to_vec(&info).unwrap_or_default();
        return write_http_response(&mut stream, 200, "OK", "application/json", &raw, None).await;
    }

    // Verify Bearer token or `?token=...` query parameter
    if !is_authorized(&headers, query, expected_token) {
        let err = serde_json::json!({
            "jsonrpc": "2.0",
            "id": null,
            "error": { "code": -32001, "message": "Unauthorized: sertakan header 'Authorization: Bearer <token>' atau '?token=<token>'." }
        });
        let raw = serde_json::to_vec(&err).unwrap_or_default();
        return write_http_response(&mut stream, 401, "Unauthorized", "application/json", &raw, None)
            .await;
    }

    // Legacy SSE stream (`GET /sse`)
    if method == "GET" && path == "/sse" {
        let mut rx = sse_tx.subscribe();
        let endpoint = format!("/messages?token={expected_token}");
        let init_headers = format!(
            "HTTP/1.1 200 OK\r\n\
             Content-Type: text/event-stream\r\n\
             Cache-Control: no-cache\r\n\
             Connection: keep-alive\r\n\
             Access-Control-Allow-Origin: *\r\n\
             \r\n\
             event: endpoint\n\
             data: {endpoint}\n\n"
        );
        stream.write_all(init_headers.as_bytes()).await?;
        stream.flush().await?;

        let mut keepalive = tokio::time::interval(std::time::Duration::from_secs(15));
        loop {
            tokio::select! {
                _ = keepalive.tick() => {
                    if stream.write_all(b": ping\n\n").await.is_err() {
                        break;
                    }
                    let _ = stream.flush().await;
                }
                msg = rx.recv() => {
                    match msg {
                        Ok(payload) => {
                            let frame = format!("event: message\ndata: {payload}\n\n");
                            if stream.write_all(frame.as_bytes()).await.is_err() {
                                break;
                            }
                            let _ = stream.flush().await;
                        }
                        Err(broadcast::error::RecvError::Lagged(_)) => continue,
                        Err(_) => break,
                    }
                }
            }
        }
        return Ok(());
    }

    // Streamable HTTP (`POST /mcp`) or SSE message endpoint (`POST /messages`)
    if method == "POST" && (path == "/mcp" || path == "/messages" || path == "/") {
        let req_val: serde_json::Value = match serde_json::from_slice(&body) {
            Ok(v) => v,
            Err(_) => {
                let err = serde_json::json!({
                    "jsonrpc": "2.0",
                    "id": null,
                    "error": { "code": -32700, "message": "Parse error: body bukan JSON valid." }
                });
                let raw = serde_json::to_vec(&err).unwrap_or_default();
                return write_http_response(
                    &mut stream,
                    400,
                    "Bad Request",
                    "application/json",
                    &raw,
                    None,
                )
                .await;
            }
        };

        let is_notification = req_val.get("id").is_none()
            || req_val
                .get("method")
                .and_then(|v| v.as_str())
                .map(|m| m.starts_with("notifications/"))
                .unwrap_or(false);

        if is_notification {
            return write_http_response(&mut stream, 202, "Accepted", "application/json", b"", None)
                .await;
        }

        let resp_val = dispatch_jsonrpc(&req_val, &dispatcher).await;
        let resp_str = serde_json::to_string(&resp_val).unwrap_or_default();
        if path == "/messages" {
            let _ = sse_tx.send(resp_str.clone());
        }
        let session_id = headers
            .get("mcp-session-id")
            .cloned()
            .unwrap_or_else(|| format!("cr-{}", &expected_token[..12]));
        return write_http_response(
            &mut stream,
            200,
            "OK",
            "application/json",
            resp_str.as_bytes(),
            Some(&session_id),
        )
        .await;
    }

    // Streamable HTTP session termination (`DELETE /mcp`)
    if method == "DELETE" && path == "/mcp" {
        return write_http_response(&mut stream, 204, "No Content", "text/plain", b"", None).await;
    }

    let nf = serde_json::json!({ "error": "Endpoint MCP tidak ditemukan. Gunakan POST /mcp atau GET /sse." });
    let raw = serde_json::to_vec(&nf).unwrap_or_default();
    write_http_response(&mut stream, 404, "Not Found", "application/json", &raw, None).await
}

fn is_authorized(headers: &HashMap<String, String>, query: &str, expected_token: &str) -> bool {
    if let Some(auth) = headers.get("authorization") {
        if let Some(tok) = auth
            .strip_prefix("Bearer ")
            .or_else(|| auth.strip_prefix("bearer "))
        {
            if tok.trim() == expected_token {
                return true;
            }
        }
    }
    if let Some(tok) = headers.get("x-mcp-token") {
        if tok.trim() == expected_token {
            return true;
        }
    }
    for pair in query.split('&') {
        if let Some((k, v)) = pair.split_once('=') {
            if k == "token" && v == expected_token {
                return true;
            }
        }
    }
    false
}

async fn write_http_response(
    stream: &mut TcpStream,
    code: u16,
    reason: &str,
    content_type: &str,
    body: &[u8],
    session_id: Option<&str>,
) -> std::io::Result<()> {
    let mut head = format!(
        "HTTP/1.1 {code} {reason}\r\n\
         Content-Type: {content_type}\r\n\
         Content-Length: {}\r\n\
         Access-Control-Allow-Origin: *\r\n\
         Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n\
         Access-Control-Allow-Headers: Authorization, Content-Type, Accept, Mcp-Session-Id, X-Mcp-Token\r\n\
         Access-Control-Expose-Headers: Mcp-Session-Id\r\n\
         Connection: close\r\n",
        body.len()
    );
    if let Some(sid) = session_id {
        head.push_str(&format!("Mcp-Session-Id: {sid}\r\n"));
    }
    head.push_str("\r\n");
    stream.write_all(head.as_bytes()).await?;
    if !body.is_empty() {
        stream.write_all(body).await?;
    }
    stream.flush().await
}

// ==================== LEGACY PROOT RAW TCP MCP ====================

async fn handle_raw_tcp_client(
    stream: TcpStream,
    dispatcher: Arc<ToolDispatcher>,
    expected_token: &str,
) -> std::io::Result<()> {
    let (reader, mut writer) = stream.into_split();
    let mut lines = BufReader::new(reader).lines();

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
        if req.get("method").and_then(|v| v.as_str()) == Some("notifications/initialized") {
            continue;
        }
        let resp = dispatch_jsonrpc(&req, &dispatcher).await;
        let mut bytes = serde_json::to_vec(&resp).unwrap_or_default();
        bytes.push(b'\n');
        writer.write_all(&bytes).await?;
        writer.flush().await?;
    }
    Ok(())
}

// ==================== SHARED JSON-RPC 2.0 MCP DISPATCHER ====================

async fn dispatch_jsonrpc(
    req: &serde_json::Value,
    dispatcher: &Arc<ToolDispatcher>,
) -> serde_json::Value {
    let id = req.get("id").cloned().unwrap_or(serde_json::Value::Null);
    let method = req.get("method").and_then(|v| v.as_str()).unwrap_or("");
    let params = req.get("params").cloned().unwrap_or(serde_json::json!({}));

    match method {
        "initialize" => {
            let client_ver = params
                .get("protocolVersion")
                .and_then(|v| v.as_str())
                .unwrap_or("2025-03-26");
            serde_json::json!({
                "jsonrpc": "2.0",
                "id": id,
                "result": {
                    "protocolVersion": client_ver,
                    "serverInfo": { "name": "codereel-mcp", "version": "1.0.0" },
                    "capabilities": { "tools": { "listChanged": false } },
                    "instructions": "CodeReel Android Studio MCP Server — kendalikan proyek, 307 template, Bedah Video (VIDEO.md), VO Google AI Studio / ElevenLabs, BGM Google Flow Lyria, dan timeline video."
                }
            })
        }
        "ping" => serde_json::json!({
            "jsonrpc": "2.0",
            "id": id,
            "result": {}
        }),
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
            let args = params
                .get("arguments")
                .cloned()
                .unwrap_or(serde_json::json!({}));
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
        "resources/list" => serde_json::json!({
            "jsonrpc": "2.0",
            "id": id,
            "result": { "resources": [] }
        }),
        "prompts/list" => serde_json::json!({
            "jsonrpc": "2.0",
            "id": id,
            "result": { "prompts": [] }
        }),
        _ => serde_json::json!({
            "jsonrpc": "2.0",
            "id": id,
            "error": { "code": -32601, "message": format!("Method not found: {method}") }
        }),
    }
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
    async fn local_mcp_server_tcp_and_streamable_http_roundtrip() {
        let cfg = AppConfig::default();
        let http = build_http_client(&cfg).unwrap();
        let secrets = Arc::new(InMemorySecretStore::new());
        let db = Arc::new(Database::open_in_memory().unwrap());
        let templates = Arc::new(RwLock::new(TemplateCatalog::empty()));
        let stock = Arc::new(StockMediaClient::new(http.clone(), secrets.clone()));
        let reach = Arc::new(WebReachClient::new(http.clone(), secrets.clone()));
        let active = Arc::new(RwLock::new(None));
        let disp = Arc::new(ToolDispatcher::new(db, templates, stock, reach, secrets, active));

        let mut srv = LocalMcpServer::start_with_options(disp, false, 0).await.unwrap();
        assert!(srv.info.running);
        assert!(srv.info.port > 0);
        let port = srv.info.port;
        let tok = srv.info.token.clone();

        // 1. Legacy Raw TCP AUTH roundtrip
        let stream = TcpStream::connect(("127.0.0.1", port)).await.unwrap();
        let (r, mut w) = stream.into_split();
        let mut lines = BufReader::new(r).lines();

        w.write_all(format!("AUTH {tok}\n").as_bytes()).await.unwrap();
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

        // 2. Universal Streamable HTTP (`/health` + `POST /mcp` with Bearer token & 401 guard)
        let health: serde_json::Value = http
            .get(format!("http://127.0.0.1:{port}/health"))
            .send()
            .await
            .unwrap()
            .json()
            .await
            .unwrap();
        assert_eq!(health["ok"], true);
        assert_eq!(health["server"], "codereel-mcp");

        let unauth = http
            .post(format!("http://127.0.0.1:{port}/mcp"))
            .json(&serde_json::json!({"jsonrpc":"2.0","id":10,"method":"tools/list"}))
            .send()
            .await
            .unwrap();
        assert_eq!(unauth.status().as_u16(), 401);

        let http_tools: serde_json::Value = http
            .post(format!("http://127.0.0.1:{port}/mcp"))
            .bearer_auth(&tok)
            .json(&serde_json::json!({"jsonrpc":"2.0","id":11,"method":"tools/list"}))
            .send()
            .await
            .unwrap()
            .json()
            .await
            .unwrap();
        assert!(http_tools.pointer("/result/tools").unwrap().as_array().unwrap().len() >= 70);

        // Query-param `?token=` also works for URL-only clients
        let http_ping: serde_json::Value = http
            .post(format!("http://127.0.0.1:{port}/mcp?token={tok}"))
            .json(&serde_json::json!({"jsonrpc":"2.0","id":12,"method":"ping"}))
            .send()
            .await
            .unwrap()
            .json()
            .await
            .unwrap();
        assert_eq!(http_ping["id"], 12);

        srv.stop();
    }
}
