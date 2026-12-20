#!/usr/bin/env node
/**
 * 用「你自己的文档目录」跑真实端到端回归（需应用 + Qdrant + 真实模型）。
 *
 * 用法：
 *   DOCS_DIR=./samples node scripts/e2e-docs.mjs
 *   DOCS_DIR=/path/to/your/docs DOCS_LIMIT=8 node scripts/e2e-docs.mjs
 *
 * 约定：DOCS_DIR 下的一级子目录名作为资料分类（如 samples/养护手册/月季养护.md -> 分类「养护手册」）；
 * 支持的文档格式：pdf / doc / docx / txt / md / html / htm。
 * 可选环境变量：BASE_URL、QDRANT_URL、QDRANT_COLLECTION、E2E_TENANT、DOCS_LIMIT（默认 6，最多 12）。
 */
import fs from 'node:fs';
import path from 'node:path';

const BASE = (process.env.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const QDRANT = (process.env.QDRANT_URL || 'http://localhost:6333').replace(/\/$/, '');
const COLL = process.env.QDRANT_COLLECTION || 'pi_studio';
const DOCS_DIR = process.env.DOCS_DIR || './samples';
const MAX_DOCS = Math.max(1, Math.min(12, parseInt(process.env.DOCS_LIMIT || '6', 10) || 6));
const TENANT = process.env.E2E_TENANT || ('docs_e2e_' + Date.now().toString(36));

const results = [];
let failures = 0;
const sessionIds = [];

function ok(name, detail) {
  results.push({ name, ok: true, detail: detail || '' });
  console.log(`PASS  ${name}${detail ? ' — ' + detail : ''}`);
}
function fail(name, err) {
  failures++;
  const msg = err && err.message ? err.message : String(err);
  results.push({ name, ok: false, detail: msg });
  console.log(`FAIL  ${name} — ${msg}`);
}
function check(cond, msg) {
  if (!cond) throw new Error(msg);
}
async function step(name, fn) {
  const t0 = Date.now();
  try {
    const detail = await fn();
    ok(name, (detail ? String(detail) + ' ' : '') + `(${Date.now() - t0}ms)`);
    return detail;
  } catch (e) {
    fail(name, e);
  }
}

async function api(method, p, opts = {}) {
  const init = { method, headers: {}, signal: AbortSignal.timeout(opts.timeoutMs || 180000) };
  if (opts.json !== undefined) {
    init.headers['Content-Type'] = 'application/json';
    init.body = JSON.stringify(opts.json);
  } else if (opts.form) {
    init.body = opts.form;
  }
  const res = await fetch(BASE + p, init);
  const text = await res.text();
  let json;
  try { json = JSON.parse(text); } catch (e) {
    throw new Error(`非 JSON 响应 HTTP ${res.status}: ${text.slice(0, 160)}`);
  }
  if (!res.ok || json.code !== 200) {
    throw new Error(`${method} ${p} 失败: ${json.message || 'HTTP ' + res.status}`);
  }
  return json.data;
}

function fileForm(filePath, fields) {
  const fd = new FormData();
  fd.append('file', new Blob([fs.readFileSync(filePath)]), path.basename(filePath));
  for (const [k, v] of Object.entries(fields || {})) fd.append(k, v);
  return fd;
}

function queryPath(base, params) {
  const usp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (Array.isArray(v)) v.forEach(x => usp.append(k, x));
    else if (v !== undefined && v !== null && v !== '') usp.append(k, v);
  }
  return base + '?' + usp.toString();
}

async function qdrantPoints(tenant) {
  const res = await fetch(`${QDRANT}/collections/${COLL}/points/scroll`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      limit: 500, with_payload: true,
      filter: { must: [{ key: 'organId', match: { value: tenant } }] }
    })
  });
  const json = await res.json();
  if (!res.ok || json.status !== 'ok') throw new Error('Qdrant scroll 失败：' + JSON.stringify(json).slice(0, 160));
  return json.result?.points || [];
}

async function postSSE(p, body, timeoutMs = 300000) {
  const res = await fetch(BASE + p, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body), signal: AbortSignal.timeout(timeoutMs)
  });
  const ct = res.headers.get('content-type') || '';
  const text = await res.text();
  if (!ct.includes('text/event-stream')) throw new Error('预期 SSE，实际：' + text.slice(0, 160));
  const events = [];
  for (const line of text.split(/\r?\n/)) {
    if (!line.startsWith('data:')) continue;
    const payload = line.slice(5).trim();
    if (!payload) continue;
    try { events.push(JSON.parse(payload)); } catch (e) { /* ignore */ }
  }
  return events;
}

const SUPPORTED = new Set(['.pdf', '.doc', '.docx', '.txt', '.md', '.html', '.htm']);

function sanitizeCategory(name) {
  const c = String(name || '').replace(/[^\u4e00-\u9fa5A-Za-z0-9_-]/g, '').slice(0, 20);
  return c || '通用';
}

/** 递归发现文档，按一级目录分类，轮询各分类挑选最多 MAX_DOCS 篇。 */
function discoverDocs(root) {
  const all = [];
  function walk(dir, rel, top) {
    for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
      if (ent.name.startsWith('.')) continue;
      const full = path.join(dir, ent.name);
      const relPath = rel ? `${rel}/${ent.name}` : ent.name;
      if (ent.isDirectory()) {
        walk(full, relPath, top || ent.name);
      } else if (SUPPORTED.has(path.extname(ent.name).toLowerCase())) {
        all.push({ full, rel: relPath, name: ent.name, category: sanitizeCategory(top || '通用') });
      }
    }
  }
  walk(root, '', '');

  const groups = new Map();
  for (const d of all) {
    if (!groups.has(d.category)) groups.set(d.category, []);
    groups.get(d.category).push(d);
  }
  const picked = [];
  for (let i = 0; picked.length < MAX_DOCS; i++) {
    let added = false;
    for (const arr of groups.values()) {
      if (arr[i] && picked.length < MAX_DOCS) {
        picked.push(arr[i]);
        added = true;
      }
    }
    if (!added) break;
  }
  const modes = ['advanced', 'rag2', 'async'];
  return picked.map((d, idx) => ({ ...d, mode: modes[idx % modes.length] }));
}

function refFiles(refs) {
  return [...new Set((refs || []).map(r => r.filename).filter(Boolean))];
}

function assertRefsInCategories(refs, allowed, label, fileCategory) {
  const files = refFiles(refs);
  check(files.length > 0, `${label}: 引用为空`);
  for (const f of files) {
    const cat = fileCategory.get(f);
    check(cat && allowed.includes(cat),
      `${label}: 分类过滤失效，引用了不允许的文档 ${f}（分类 ${cat || '未知'}）`);
  }
  return files;
}

async function ingestDoc(doc) {
  if (doc.mode === 'async') {
    const job = await api('POST', queryPath('/rag/ingest/async', {
      organId: TENANT, mode: 'advanced', category: doc.category
    }), { form: fileForm(doc.full) });
    check(job && job.jobId, '未返回 jobId');
    let last = job;
    for (let i = 0; i < 120; i++) {
      if (last.status === 'SUCCESS' || last.status === 'FAILED') break;
      await new Promise(r => setTimeout(r, 700));
      last = await api('GET', '/rag/ingest/jobs/' + encodeURIComponent(job.jobId));
    }
    check(last.status === 'SUCCESS', `异步任务失败: ${last.status} ${last.error || ''}`);
    check(last.resultCount > 0, '切片数为 0');
    return `异步入库 切片=${last.resultCount}`;
  }
  const endpoint = doc.mode === 'rag2' ? '/rag/v2/ingest' : '/rag/advanced/ingest';
  const n = await api('POST', queryPath(endpoint, { organId: TENANT, category: doc.category }),
    { form: fileForm(doc.full) });
  check(n > 0, '切片数为 0');
  return `${doc.mode} 切片=${n}`;
}

async function main() {
  console.log(`\n== PI Studio 文档端到端回归 ==\n应用: ${BASE}\nQdrant: ${QDRANT}/${COLL}\n文档目录: ${path.resolve(DOCS_DIR)}\n测试租户: ${TENANT}\n`);
  check(fs.existsSync(DOCS_DIR), `文档目录不存在：${path.resolve(DOCS_DIR)}`);
  const docs = discoverDocs(DOCS_DIR);
  check(docs.length > 0, `目录下没有找到支持的文档（pdf/doc/docx/txt/md/html）：${path.resolve(DOCS_DIR)}`);
  const fileCategory = new Map(docs.map(d => [d.name, d.category]));
  console.log('待测文档：');
  for (const d of docs) console.log(`  - [${d.category}/${d.mode}] ${d.rel}`);

  await step('应用连通性检查', async () => {
    const health = await api('GET', '/flower/health');
    check(health === 'OK', '健康检查异常');
    return 'OK';
  });

  // 1. 入库
  for (const doc of docs) {
    await step(`入库[${doc.category}/${doc.mode}] ${doc.name}`, () => ingestDoc(doc));
  }

  await step('Qdrant 数据与分类聚合', async () => {
    const points = await qdrantPoints(TENANT);
    check(points.length > 0, 'Qdrant 无测试租户数据');
    const cats = await api('GET', `/knowledge/categories?organId=${encodeURIComponent(TENANT)}`);
    const map = Object.fromEntries((cats.categories || []).map(c => [c.category, c.documents]));
    check(cats.totalDocuments === docs.length, `文档总数应为 ${docs.length}，实际 ${cats.totalDocuments}`);
    for (const c of new Set(docs.map(d => d.category))) check(map[c] > 0, '缺少分类: ' + c);
    return `points=${points.length} documents=${cats.totalDocuments} 分类=${JSON.stringify(map)}`;
  });

  const first = docs[0];
  const second = docs[1] || docs[0];
  const stem = (d) => path.basename(d.name, path.extname(d.name));
  const categories = [...new Set(docs.map(d => d.category))];

  // 2. 分类过滤问答
  await step(`高级 RAG：按分类「${first.category}」提问`, async () => {
    const data = await api('POST', queryPath('/rag/advanced/ask', {
      question: `请根据资料介绍一下《${stem(first)}》的主要内容。`,
      organId: TENANT, categories: [first.category]
    }), { json: [] });
    check(data.answer && data.answer.trim().length > 0, '回答为空');
    const files = assertRefsInCategories(data.references, [first.category], '高级 RAG', fileCategory);
    return `引用=${files.join(',')}`;
  });

  await step(`RAG 2.0：按分类「${second.category}」提问`, async () => {
    const data = await api('POST', queryPath('/rag/v2/ask', {
      question: `《${stem(second)}》里重点讲了哪些内容？`,
      organId: TENANT, categories: [second.category]
    }), { json: [] });
    check(data.answer && data.answer.trim().length > 0, '回答为空');
    const files = assertRefsInCategories(data.references, [second.category], 'RAG 2.0', fileCategory);
    return `引用=${files.join(',')} 阶段=${(data.stages || []).map(s => s.stage).join('→')}`;
  });

  await step('统一问答 SSE 流式（查资料回答）', async () => {
    const events = await postSSE('/chat/stream', {
      question: `请简要总结《${stem(first)}》的要点。`,
      mode: 'advanced', organId: TENANT, categories: [first.category]
    });
    check(events[0]?.type === 'meta' && events[0].sessionId, '首帧应为 meta');
    sessionIds.push(events[0].sessionId);
    const refsEvent = events.find(e => e.type === 'references');
    const files = assertRefsInCategories(refsEvent?.references || [], [first.category], 'SSE', fileCategory);
    const delta = events.filter(e => e.type === 'delta').map(e => e.text).join('');
    check(delta.trim().length > 0, '回答为空');
    check(events[events.length - 1].type === 'done', '最后一帧应为 done');
    return `delta帧=${events.filter(e => e.type === 'delta').length} 引用=${files.join(',')}`;
  });

  await step('深度思考 SSE（拆解 → 检索 → 初稿 → 自检 → 答案）', async () => {
    const events = await postSSE('/chat/stream', {
      question: `请结合所选资料，简要总结这些资料的主要内容并给出使用建议。`,
      mode: 'deep', organId: TENANT, categories
    });
    check(events[0]?.type === 'meta' && events[0].sessionId, '首帧应为 meta');
    sessionIds.push(events[0].sessionId);
    const steps = events.filter(e => e.type === 'step').map(e => e.step + ':' + e.status);
    check(steps.some(s => s.startsWith('verify:done')), '缺少 verify 步骤');
    const refsEvent = events.find(e => e.type === 'references');
    const files = assertRefsInCategories(refsEvent?.references || [], categories, '深度思考', fileCategory);
    const delta = events.filter(e => e.type === 'delta').map(e => e.text).join('');
    check(delta.trim().length > 0, '最终答案为空');
    return `步骤=${steps.length} 引用=${files.slice(0, 3).join(',')} 答案长度=${delta.length}`;
  });

  if (categories.length >= 2) {
    await step('分类隔离：限定一个分类时不应引用其他分类的文档', async () => {
      const only = categories[categories.length - 1];
      const data = await api('POST', queryPath('/rag/v2/ask', {
        question: `请介绍《${stem(first)}》的主要内容。`,
        organId: TENANT, categories: [only]
      }), { json: [] });
      const files = refFiles(data.references);
      for (const f of files) {
        const cat = fileCategory.get(f);
        if (cat) check(cat === only, `分类隔离失效，引用了 ${f}（${cat}）`);
      }
      return `限定=${only} 引用=${files.join(',') || '（无）'}`;
    });
  }

  // 3. 评测
  await step('质量评测接口（使用所选文档生成 1 道题）', async () => {
    const report = await api('POST', '/eval/run', {
      json: {
        mode: 'rag2', organId: TENANT, categories: [first.category], limit: 1,
        cases: [{ id: 'doc1', question: `《${stem(first)}》主要讲了什么？`, expectKeyword: stem(first) }]
      },
      timeoutMs: 300000
    });
    check(report.total === 1 && report.succeeded === 1, `评测成功数异常 ${report.succeeded}/${report.total}`);
    return `命中率=${report.retrievalHitRate} 相关性=${report.avgAnswerRelevance} 忠实度=${report.avgFaithfulness} 平均耗时=${report.avgLatencyMs}ms`;
  });

  // 4. 清理
  await step('清理测试租户数据与会话', async () => {
    await api('DELETE', `/rag/advanced/documents?organId=${encodeURIComponent(TENANT)}`);
    const points = await qdrantPoints(TENANT);
    check(points.length === 0, '清理后 Qdrant 仍有残留: ' + points.length);
    for (const id of sessionIds) {
      try { await api('DELETE', '/conversations/' + encodeURIComponent(id)); } catch (e) { /* ignore */ }
    }
    return `已清理 ${sessionIds.length} 个会话`;
  });
}

main().catch(e => fail('脚本执行异常', e)).finally(() => {
  console.log('\n========== 文档回归测试汇总 ==========');
  console.log(`总计: ${results.length}  通过: ${results.length - failures}  失败: ${failures}`);
  if (failures > 0) {
    console.log('失败项:');
    results.filter(r => !r.ok).forEach(r => console.log(' - ' + r.name + ': ' + r.detail));
  }
  process.exit(failures > 0 ? 1 : 0);
});