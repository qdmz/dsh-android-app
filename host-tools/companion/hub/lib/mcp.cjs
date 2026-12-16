'use strict';
// 极简 MCP（Streamable HTTP，JSON 响应，不开 SSE 流）。零依赖。
// 支持：initialize / notifications/* / ping / tools/list / tools/call。GET/DELETE 回 405（规范允许）。
const crypto = require('crypto');

const PROTOCOL = '2025-03-26';

function textResult(obj, isError = false) {
  const text = typeof obj === 'string' ? obj : JSON.stringify(obj, null, 2);
  return { content: [{ type: 'text', text }], ...(isError ? { isError: true } : {}) };
}

/**
 * server = { name, version, instructions?, tools: () => [{ name, description, inputSchema, handler(args, ctx) }] }
 * 返回 async (req, res, body) => void
 */
function createMcpHandler(server) {
  return async function handle(req, res, body) {
    if (req.method !== 'POST') {
      res.writeHead(405, { allow: 'POST', 'content-type': 'application/json' });
      return res.end(JSON.stringify({ error: 'use POST (Streamable HTTP, JSON responses)' }));
    }
    const batch = Array.isArray(body);
    const msgs = batch ? body : [body];
    const out = [];
    let sessionId = req.headers['mcp-session-id'];
    for (const m of msgs) {
      if (!m || typeof m !== 'object' || m.jsonrpc !== '2.0') { out.push({ jsonrpc: '2.0', id: null, error: { code: -32600, message: 'Invalid Request' } }); continue; }
      if (m.id === undefined || m.id === null) continue; // 通知 / 响应：不回
      try {
        out.push({ jsonrpc: '2.0', id: m.id, result: await dispatch(server, m, req) });
        if (m.method === 'initialize' && !sessionId) sessionId = crypto.randomUUID();
      } catch (e) {
        out.push({ jsonrpc: '2.0', id: m.id, error: { code: e.rpcCode || -32603, message: String(e.message || e) } });
      }
    }
    const headers = { 'content-type': 'application/json', 'cache-control': 'no-store' };
    if (sessionId) headers['mcp-session-id'] = sessionId;
    if (!out.length) { res.writeHead(202, headers); return res.end(); }
    res.writeHead(200, headers);
    res.end(JSON.stringify(batch ? out : out[0]));
  };
}

async function dispatch(server, m, req) {
  switch (m.method) {
    case 'initialize':
      return {
        protocolVersion: (m.params && m.params.protocolVersion) || PROTOCOL,
        capabilities: { tools: { listChanged: false } },
        serverInfo: { name: server.name, version: server.version },
        ...(server.instructions ? { instructions: server.instructions } : {}),
      };
    case 'ping': return {};
    case 'tools/list':
      return { tools: server.tools().map((t) => ({ name: t.name, description: t.description, inputSchema: t.inputSchema || { type: 'object', properties: {} }, ...(t.annotations ? { annotations: t.annotations } : {}) })) };
    case 'tools/call': {
      const name = m.params && m.params.name;
      const tool = server.tools().find((t) => t.name === name);
      if (!tool) throw Object.assign(new Error('unknown tool: ' + name), { rpcCode: -32602 });
      try {
        const r = await tool.handler((m.params && m.params.arguments) || {}, { req });
        return r && Array.isArray(r.content) && r.content.every((c) => c && c.type) ? r : textResult(r == null ? 'ok' : r);
      } catch (e) {
        return textResult(String((e && e.message) || e), true);
      }
    }
    case 'resources/list': return { resources: [] };
    case 'prompts/list': return { prompts: [] };
    default:
      throw Object.assign(new Error('method not found: ' + m.method), { rpcCode: -32601 });
  }
}

module.exports = { createMcpHandler, textResult, PROTOCOL };
