#!/usr/bin/env node
// 测试用假 CLI：以 claude / codex / gemini / qwen / opencode / pi / dsh 等名字被调用，模拟真实 agent 的非交互模式。
// 行为由提示词里的关键字决定：拆分 → 回 JSON 数组；汇总 → CONCLUSION；SLEEP → 起子进程长睡（测进程组被杀）；FAIL → 非 0 退出；WRITE + 可写参数 → 在 cwd 写文件。
'use strict';
const fs = require('fs'); const path = require('path'); const { spawn } = require('child_process');
const name = path.basename(process.argv[1]).replace(/\.c?js$/, '');
const args = process.argv.slice(2);
if (args.includes('--version') || args.includes('-V')) { console.log(`${name} 1.2.${name.length} (fake)`); process.exit(0); }
const WRITE_FLAGS = ['acceptEdits', '--full-auto', 'auto_edit', 'auto-edit', 'workspace-write', '--allow-write'];
const READ_FLAGS = ['plan', 'read-only', 'default', 'read,grep,find,ls', '--readonly'];
const canWrite = args.some((a) => WRITE_FLAGS.includes(a)) || (name === 'opencode' && !args.includes('--agent')) || (name === 'pi' && !args.includes('--tools'));
let prompt = '';
const pi = args.indexOf('-p');
if (pi >= 0 && args[pi + 1] && !args[pi + 1].startsWith('--')) prompt = args[pi + 1];
else prompt = args.filter((a) => !a.startsWith('-')).pop() || '';
const run = (p) => {
  if (process.env.FAKE_LOG) fs.appendFileSync(path.join(process.env.FAKE_LOG, name + '.log'), JSON.stringify({ args, cwd: process.cwd(), canWrite, env: process.env.FAKE_SECRET || '', prompt: p.slice(0, 200) }) + '\n');
  if (/FAIL/.test(p) && !/Synthesize|Combine/.test(p)) { console.error('fake failure from ' + name); process.exit(3); }
  if (/SLEEP/.test(p)) {
    const c = spawn('sleep', ['60'], { stdio: 'ignore' });
    if (process.env.FAKE_LOG) fs.writeFileSync(path.join(process.env.FAKE_LOG, name + '.child.pid'), String(c.pid));
    process.stdout.write('sleeping…\n'); setTimeout(() => {}, 60000); return;
  }
  const m = p.match(/exactly (\d+) independent/);
  if (m) { const n = +m[1]; console.log(JSON.stringify(Array.from({ length: n }, (_, i) => `subtask ${i + 1} for goal`))); return; }
  if (/Synthesize ONE conclusion|Combine their results/.test(p)) { console.log(`CONCLUSION by ${name}: ${(p.match(/^### /gm) || []).length} parts`); return; }
  if (/WRITE/.test(p) && canWrite) { fs.writeFileSync(path.join(process.cwd(), name + '.txt'), 'written by ' + name); console.log(`${name} wrote ${name}.txt`); return; }
  const first = p.split('\n')[0].slice(0, 80);
  console.log(`${name} answer (${canWrite ? 'rw' : 'ro'}): ${first}`);
};
if (!prompt || prompt === '-') { let b = ''; process.stdin.setEncoding('utf8'); process.stdin.on('data', (c) => { b += c; }); process.stdin.on('end', () => run(b)); }
else { process.stdin.resume(); process.stdin.on('data', () => {}); run(prompt); }
