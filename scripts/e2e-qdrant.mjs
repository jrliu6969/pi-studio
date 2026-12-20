#!/usr/bin/env node
/**
 * PI Studio 真实 Qdrant + 真实模型端到端冒烟脚本。
 * 使用前需启动应用（默认 http://localhost:8080）与 Qdrant（默认 http://localhost:6333）。
 *
 * 覆盖：连通性 → 多分类入库（同步/异步）→ Qdrant 元数据 → 分类接口 → 分类过滤检索
 *      → 统一问答/流式/深度思考 → 评测 → BM25 重建 → 删除与重传一致 → 清理
 *
 * 用法：node scripts/e2e-qdrant.mjs
 * 环境变量：BASE_URL、QDRANT_URL、QDRANT_COLLECTION、E2E_TENANT
 */
const BASE = (process.env.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const QDRANT = (process.env.QDRANT_URL || 'http://localhost:6333').replace(/\/$/, '');
const COLL = process.env.QDRANT_COLLECTION || 'pi_studio';
const TENANT = process.env.E2E_TENANT || ('e2e_' + Date.now().toString(36));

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

async function api(method, path, opts = {}) {
  const init = { method, headers: {}, signal: AbortSignal.timeout(opts.timeoutMs || 120000) };
  if (opts.json !== undefined) {
    init.headers['Content-Type'] = 'application/json';
    init.body = JSON.stringify(opts.json);
  } else if (opts.form) {
    init.body = opts.form;
  }
  const res = await fetch(BASE + path, init);
  const text = await res.text();
  let json;
  try { json = JSON.parse(text); } catch (e) { throw new Error(`非 JSON 响应 HTTP ${res.status}: ${text.slice(0, 200)}`); }
  if (!res.ok || json.code !== 200) throw new Error(`${method} ${path} 失败: ${json.message || 'HTTP ' + res.status}`);
  return json.data;
}

function fileForm(filename, content, fields) {
  const fd = new FormData();
  fd.append('file', new Blob([content], { type: 'text/plain;charset=utf-8' }), filename);
  for (const [k, v] of Object.entries(fields)) fd.append(k, v);
  return fd;
}

async function qdrantPoints(tenant) {
  const res = await fetch(`${QDRANT}/collections/${COLL}/points/scroll`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      limit: 200,
      with_payload: true,
      filter: { must: [{ key: 'organId', match: { value: tenant } }] }
    })
  });
  const json = await res.json();
  if (!res.ok || json.status !== 'ok') throw new Error('Qdrant scroll 失败: ' + JSON.stringify(json).slice(0, 200));
  return json.result?.points || [];
}

async function postSSE(path, body, timeoutMs = 240000) {
  const res = await fetch(BASE + path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(timeoutMs)
  });
  const ct = res.headers.get('content-type') || '';
  const text = await res.text();
  if (!ct.includes('text/event-stream')) {
    throw new Error('预期 SSE，实际响应: ' + text.slice(0, 200));
  }
  const events = [];
  for (const line of text.split(/\r?\n/)) {
    if (!line.startsWith('data:')) continue;
    const payload = line.slice(5).trim();
    if (!payload) continue;
    try { events.push(JSON.parse(payload)); } catch (e) { /* ignore */ }
  }
  return events;
}

const CARE = `月季养护手册
月季喜阳光充足、通风良好的环境，每天建议保证 6 小时以上光照。
浇水遵循“见干见湿”，盆土表面干燥后一次浇透，避免积水导致烂根。
生长期每 10 到 15 天施一次稀薄复合肥，花期前可增施磷钾肥。
定期修剪残花与过密枝条，有助于通风和复花。冬季减少浇水并停止施肥。
叶片发黄常见原因：浇水过多导致烂根、光照不足或缺铁缺镁。`;

const POLICY = `差旅与报销制度流程
员工出差前需填写出差申请，经部门负责人审批后方可预订交通与住宿。
出差结束后 3 个工作日内提交报销申请，并附上发票原件与行程单。
报销金额超过 2000 元需财务负责人二级审批；发票抬头必须为公司全称。
电子发票需打印并签署报销人姓名，粘贴在报销单背面。`;

const POTHOS = `绿萝水培养护笔记
绿萝可以水培也可以土培，水培时每 7 天换一次清水，保持根系清洁。
绿萝耐阴但不耐寒，适宜生长温度为 15 到 28 摄氏度，避免阳光直射。
水培绿萝可以每月补充少量水培营养液，叶片发黄时可检查水质与光照。`;

const CARE_FILE = 'e2e-care-manual.txt';
const POLICY_FILE = 'e2e-expense-policy.txt';
const POTHOS_FILE = 'e2e-pothos.txt';

async function main() {
  console.log(`\n== PI Studio 真实 Qdrant 端到端测试 ==\n本机应用: ${BASE}\nQdrant: ${QDRANT} 集合: ${COLL}\n测试租户: ${TENANT}\n`);

  // 1. 连通性
  await step('应用健康检查', async () => {
    const data = await api('GET', '/flower/health');
    check(data === 'OK', '健康检查返回异常: ' + data);
  });
  await step('Qdrant 连接与集合检查', async () => {
    const res = await fetch(`${QDRANT}/collections/${COLL}`);
    const json = await res.json();
    check(res.ok && json.status === 'ok', 'Qdrant 不可达或集合不存在');
    const r = json.result || {};
    const dim = r.config?.params?.vectors?.size;
    check(dim > 0, '集合向量维度异常');
    return `status=${r.status} points=${r.points_count} dim=${dim}`;
  });

  // 2. 多方式入库 + 分类
  const careCount = await step('高级 RAG 入库（分类=养护手册）', async () => {
    const n = await api('POST', '/rag/advanced/ingest', {
      form: fileForm(CARE_FILE, CARE, { organId: TENANT, category: '养护手册' })
    });
    check(n > 0, '切片数应大于 0');
    return `切片数=${n}`;
  });
  await step('RAG2 父子切片入库（分类=制度流程）', async () => {
    const n = await api('POST', '/rag/v2/ingest', {
      form: fileForm(POLICY_FILE, POLICY, { organId: TENANT, category: '制度流程' })
    });
    check(n > 0, '切片数应大于 0');
    return `切片数=${n}`;
  });
  await step('异步入库（分类=养护手册）', async () => {
    const job = await api('POST', '/rag/ingest/async?organId=' + encodeURIComponent(TENANT) +
      '&mode=advanced&category=' + encodeURIComponent('养护手册'), {
      form: fileForm(POTHOS_FILE, POTHOS, {})
    });
    check(job && job.jobId, '未返回 jobId');
    let last = job;
    for (let i = 0; i < 90; i++) {
      if (last.status === 'SUCCESS' || last.status === 'FAILED') break;
      await new Promise(r => setTimeout(r, 700));
      last = await api('GET', '/rag/ingest/jobs/' + encodeURIComponent(job.jobId));
    }
    check(last.status === 'SUCCESS', '异步任务未成功: ' + last.status + ' ' + (last.error || ''));
    check(last.resultCount > 0, '异步入库切片数为 0');
    return `jobId=${job.jobId} 切片数=${last.resultCount} 分类=${last.category}`;
  });

  // 3. Qdrant 元数据 & 分类/文档接口
  await step('Qdrant 向量与分类元数据', async () => {
    const points = await qdrantPoints(TENANT);
    check(points.length > 0, 'Qdrant 中没有该租户向量数据');
    const files = new Set(points.map(p => p.payload?.filename));
    const cats = new Set(points.map(p => p.payload?.category));
    check(files.has(CARE_FILE), '缺少养护手册向量');
    check(files.has(POLICY_FILE), '缺少制度流程向量');
    check(files.has(POTHOS_FILE), '缺少异步入库向量');
    check(cats.has('养护手册') && cats.has('制度流程'), '分类元数据缺失: ' + [...cats]);
    return `points=${points.length} files=${files.size} categories=${[...cats].join('/')}`;
  });
  await step('资料分类聚合接口', async () => {
    const data = await api('GET', '/knowledge/categories?organId=' + encodeURIComponent(TENANT));
    const map = Object.fromEntries((data.categories || []).map(c => [c.category, c.documents]));
    check(map['养护手册'] === 2, '养护手册文档数应为 2，实际 ' + map['养护手册']);
    check(map['制度流程'] === 1, '制度流程文档数应为 1，实际 ' + map['制度流程']);
    check(data.totalDocuments === 3, '总文档数应为 3');
    return JSON.stringify(map);
  });
  await step('文档列表按分类过滤', async () => {
    const all = await api('GET', `/rag/docs?organId=${encodeURIComponent(TENANT)}&page=1&size=20`);
    check(all.total === 3, '文档总数应为 3，实际 ' + all.total);
    const care = await api('GET', `/rag/docs?organId=${encodeURIComponent(TENANT)}&category=${encodeURIComponent('养护手册')}&page=1&size=20`);
    check(care.total === 2, '养护手册文档数应为 2，实际 ' + care.total);
  });

  // 4. 检索问答 + 分类过滤
  let careDocId = null;
  await step('基础 RAG 问答（真实向量检索）', async () => {
    const ans = await api('POST', `/rag/ask?question=${encodeURIComponent('月季应该怎么浇水和施肥')}&organId=${encodeURIComponent(TENANT)}`);
    check(typeof ans === 'string' && ans.trim().length > 0, '回答为空');
    return ans.trim().slice(0, 40);
  });

  await step('统一问答：直接模式 SSE 真流式', async () => {
    const events = await postSSE('/chat/stream', { question: '请用两句话打个招呼。', mode: 'basic' });
    check(events[0].type === 'meta' && events[0].sessionId, '首帧应为 meta');
    sessionIds.push(events[0].sessionId);
    const deltas = events.filter(e => e.type === 'delta' && e.text);
    check(deltas.length >= 1, '未收到 delta 文本帧');
    check(events[events.length - 1].type === 'done', '最后一帧应为 done');
    return `事件=${events.length} delta帧=${deltas.length}`;
  });

  await step('统一问答：RAG2 模式 SSE 真流式 + 分类过滤', async () => {
    const events = await postSSE('/chat/stream', {
      question: '月季怎么养护？', mode: 'rag2', organId: TENANT, categories: ['养护手册']
    });
    check(events[0].type === 'meta' && events[0].sessionId, '首帧应为 meta');
    sessionIds.push(events[0].sessionId);
    const refsEvent = events.find(e => e.type === 'references');
    const files = (refsEvent?.references || []).map(r => r.filename);
    check(files.length > 0, '缺少 references 帧');
    check(files.every(f => f !== POLICY_FILE), '分类过滤失效: ' + files.join(','));
    const deltas = events.filter(e => e.type === 'delta' && e.text);
    check(deltas.length >= 1, '未收到 delta 文本帧');
    check(events[events.length - 1].type === 'done', '最后一帧应为 done');
    return `delta帧=${deltas.length} 引用=${files.join(',')}`;
  });

  await step('高级 RAG 分类过滤：只查养护手册', async () => {
    const data = await api('POST', `/rag/advanced/ask?question=${encodeURIComponent('月季怎么养护')}&organId=${encodeURIComponent(TENANT)}&categories=${encodeURIComponent('养护手册')}`, { json: [] });
    check(data.answer && data.answer.trim().length > 0, '回答为空');
    const files = (data.references || []).map(r => r.filename);
    check(files.length > 0, '引用为空');
    check(files.every(f => f !== POLICY_FILE), '分类过滤失效：混入了制度流程文档: ' + files.join(','));
    check(files.some(f => f === CARE_FILE || f === POTHOS_FILE), '未引用养护手册资料');
    return `引用=${files.join(',')}`;
  });

  await step('高级 RAG 分类过滤：只查制度流程', async () => {
    const data = await api('POST', `/rag/advanced/ask?question=${encodeURIComponent('差旅报销需要怎么操作')}&organId=${encodeURIComponent(TENANT)}&categories=${encodeURIComponent('制度流程')}`, { json: [] });
    const files = (data.references || []).map(r => r.filename);
    check(files.length > 0, '引用为空');
    check(files.every(f => f !== CARE_FILE && f !== POTHOS_FILE), '分类过滤失效：混入了养护手册文档: ' + files.join(','));
    check(files.some(f => f === POLICY_FILE), '未引用制度流程资料');
    return `引用=${files.join(',')}`;
  });

  await step('RAG 2.0 混合检索 + 分类过滤', async () => {
    const data = await api('POST', `/rag/v2/ask?question=${encodeURIComponent('月季叶子发黄可能是什么原因')}&organId=${encodeURIComponent(TENANT)}&categories=${encodeURIComponent('养护手册')}`, { json: [] });
    check(data.answer && data.answer.trim().length > 0, '回答为空');
    const files = (data.references || []).map(r => r.filename);
    check(files.length > 0, '引用为空');
    check(files.every(f => f !== POLICY_FILE), '分类过滤失效: ' + files.join(','));
    check(data.stages && data.stages.length > 0, '缺少阶段耗时');
    return `引用=${files.join(',')} 阶段=${(data.stages || []).map(s => s.stage).join('→')}`;
  });

  await step('统一问答：RAG2 多轮 + 会话持久化', async () => {
    const first = await api('POST', '/chat/ask', {
      json: { question: '月季浇水要注意什么？', mode: 'rag2', organId: TENANT, categories: ['养护手册'] }
    });
    check(first.sessionId && first.answer, '首轮返回异常');
    sessionIds.push(first.sessionId);
    const second = await api('POST', '/chat/ask', {
      json: { sessionId: first.sessionId, question: '那施肥呢？', mode: 'rag2', organId: TENANT, categories: ['养护手册'] }
    });
    check(second.sessionId === first.sessionId, '会话 ID 不一致');
    const conv = await api('GET', '/conversations/' + encodeURIComponent(first.sessionId));
    check((conv.messages || []).length === 4, '会话应有 4 条消息，实际 ' + (conv.messages || []).length);
    return `session=${first.sessionId} 消息数=${conv.messages.length}`;
  });

  await step('统一问答：高级模式 SSE 流式 + 分类过滤', async () => {
    const events = await postSSE('/chat/stream', {
      question: '报销需要准备哪些材料？', mode: 'advanced', organId: TENANT, categories: ['制度流程']
    });
    check(events.length > 0, '未收到 SSE 事件');
    check(events[0].type === 'meta' && events[0].sessionId, '首帧应为 meta');
    sessionIds.push(events[0].sessionId);
    const refsEvent = events.find(e => e.type === 'references');
    const files = (refsEvent?.references || []).map(r => r.filename);
    check(files.length > 0 && files.some(f => f === POLICY_FILE), '流式引用缺少制度流程文档: ' + files.join(','));
    check(files.every(f => f !== CARE_FILE), '分类过滤失效: ' + files.join(','));
    const delta = events.find(e => e.type === 'delta' && e.text);
    check(delta && delta.text.trim().length > 0, '缺少 delta 文本');
    check(events[events.length - 1].type === 'done', '最后一帧应为 done');
    return `事件=${events.length} 引用=${files.join(',')}`;
  });

  await step('统一问答：深度思考真实流程（步骤事件）', async () => {
    const events = await postSSE('/chat/stream', {
      question: '绿萝水培应该注意什么？', mode: 'deep', organId: TENANT, categories: ['养护手册']
    });
    const steps = events.filter(e => e.type === 'step').map(e => e.step + ':' + e.status);
    check(steps.some(s => s.startsWith('plan:')), '缺少 plan 步骤');
    check(steps.some(s => s.startsWith('retrieve:')), '缺少 retrieve 步骤');
    check(steps.some(s => s.startsWith('draft:')), '缺少 draft 步骤');
    check(steps.some(s => s.startsWith('verify:done')), '缺少 verify 完成步骤');
    const refsEvent = events.find(e => e.type === 'references');
    const files = (refsEvent?.references || []).map(r => r.filename);
    check(files.length > 0 && files.every(f => f !== POLICY_FILE), '深度思考分类过滤失效: ' + files.join(','));
    const delta = events.filter(e => e.type === 'delta').map(e => e.text).join('');
    check(delta.trim().length > 0, '深度思考最终答案为空');
    check(events[events.length - 1].type === 'done', '最后一帧应为 done');
    const deepSession = events[0].sessionId;
    sessionIds.push(deepSession);
    const conv = await api('GET', '/conversations/' + encodeURIComponent(deepSession));
    const assistant = (conv.messages || []).find(m => m.role === 'assistant');
    check(assistant && Array.isArray(assistant.steps) && assistant.steps.length > 0,
      '深度思考步骤未持久化到会话历史');
    return `步骤=${steps.length} 已持久化=${assistant.steps.length} 引用=${files.join(',')} 答案长度=${delta.length}`;
  });

  await step('统一问答：直接回答（不依赖 Qdrant）', async () => {
    const data = await api('POST', '/chat/ask', { json: { question: '请用一句话打个招呼。', mode: 'basic' } });
    check(data.sessionId && data.answer && data.answer.trim().length > 0, '直接回答为空');
    sessionIds.push(data.sessionId);
    return data.answer.trim().slice(0, 40);
  });

  // 5. 评测
  await step('质量评测接口（真实模型 + 分类）', async () => {
    const report = await api('POST', '/eval/run', {
      json: {
        mode: 'rag2', organId: TENANT, categories: ['养护手册'], limit: 1,
        cases: [{ id: 'e2e1', question: '月季怎么浇水？', expectKeyword: '月季' }]
      },
      timeoutMs: 180000
    });
    check(report.total === 1 && report.succeeded === 1, `评测成功数异常: ${report.succeeded}/${report.total}`);
    check(report.cases[0].retrievalHit === true, '检索命中应为 true');
    const latest = await api('GET', '/eval/latest');
    check(latest && latest.id === report.id, 'latest 未返回本次报告');
    return `命中率=${report.retrievalHitRate} 相关性=${report.avgAnswerRelevance} 忠实度=${report.avgFaithfulness} 耗时=${report.avgLatencyMs}ms`;
  });

  // 6. BM25 重建
  await step('RAG2 reindex 重建 BM25（Qdrant scroll 全量）', async () => {
    const points = await qdrantPoints(TENANT);
    const n = await api('POST', `/rag/v2/reindex?organId=${encodeURIComponent(TENANT)}`);
    check(n === points.length, `reindex 返回 ${n}，但 Qdrant 中该租户共有 ${points.length} 个点（应全量拉取）`);
    check(n > 0, 'reindex 返回 0（向量检索或索引失败）');
    return `重建文档数=${n}（= Qdrant 点数）`;
  });

  await step('RAG2 BM25/混合检索可用', async () => {
    const data = await api('POST', `/rag/v2/ask?question=${encodeURIComponent('绿萝水培换水频率')}&organId=${encodeURIComponent(TENANT)}&categories=${encodeURIComponent('养护手册')}`, { json: [] });
    const refs = data.references || [];
    check(refs.length > 0, '引用为空');
    const sources = [...new Set(refs.map(r => r.source))];
    const files = refs.map(r => r.filename);
    check(files.every(f => f !== POLICY_FILE), '分类过滤失效');
    return `来源=${sources.join(',')} 文件=${[...new Set(files)].join(',')}`;
  });

  // 7. 删除一致性
  await step('单篇删除：向量/元数据同步移除', async () => {
    const docs = await api('GET', `/rag/docs?organId=${encodeURIComponent(TENANT)}&category=${encodeURIComponent('制度流程')}&page=1&size=20`);
    check(docs.documents && docs.documents.length === 1, '未找到制度流程测试文档');
    const docId = docs.documents[0].docId;
    await api('DELETE', `/rag/docs?docId=${encodeURIComponent(docId)}`);
    const points = await qdrantPoints(TENANT);
    const files = new Set(points.map(p => p.payload?.filename));
    check(!files.has(POLICY_FILE), '删除后 Qdrant 中仍有制度流程向量');
    check(files.has(CARE_FILE), '误删了其他文档');
    const cats = await api('GET', `/knowledge/categories?organId=${encodeURIComponent(TENANT)}`);
    check(!(cats.categories || []).some(c => c.category === '制度流程'), '删除后分类仍残留制度流程');
    return `docId=${docId}`;
  });

  await step('删除后重新上传同内容到原分类（去重清理验证）', async () => {
    const n = await api('POST', '/rag/advanced/ingest', {
      form: fileForm(POLICY_FILE, POLICY, { organId: TENANT, category: '制度流程' })
    });
    check(n > 0, '重新上传切片数为 0（去重指纹未清理）');
    const cats = await api('GET', `/knowledge/categories?organId=${encodeURIComponent(TENANT)}`);
    check((cats.categories || []).some(c => c.category === '制度流程'), '重传后分类未恢复');
    return `切片数=${n}`;
  });

  // 8. 反馈
  await step('反馈提交与统计', async () => {
    const before = await api('GET', '/feedback/stats');
    const rec = await api('POST', '/feedback', {
      json: { question: 'E2E 测试问题', answer: 'E2E 测试回答', rating: 'up', mode: 'rag2', reason: 'e2e' }
    });
    check(rec && rec.id, '反馈未返回 id');
    const after = await api('GET', '/feedback/stats');
    check((after.total || 0) === (before.total || 0) + 1, '反馈总数未增加');
    const list = await api('GET', '/feedback/list?limit=5');
    check(list.some(f => f.id === rec.id), '反馈明细中未找到新记录');
    return `feedbackId=${rec.id}`;
  });

  // 9. 清理测试租户
  await step('清理测试租户全部知识库数据', async () => {
    await api('DELETE', `/rag/advanced/documents?organId=${encodeURIComponent(TENANT)}`);
    const points = await qdrantPoints(TENANT);
    check(points.length === 0, '清理后 Qdrant 仍有残留向量: ' + points.length);
    const cats = await api('GET', `/knowledge/categories?organId=${encodeURIComponent(TENANT)}`);
    check((cats.categories || []).length === 0 && cats.totalDocuments === 0, '清理后分类仍残留');
    const docs = await api('GET', `/rag/docs?organId=${encodeURIComponent(TENANT)}&page=1&size=20`);
    check(docs.total === 0, '清理后文档列表仍残留');
    return 'OK';
  });
  await step('清理测试会话', async () => {
    for (const id of sessionIds) {
      try { await api('DELETE', '/conversations/' + encodeURIComponent(id)); } catch (e) { /* ignore */ }
    }
    return `已删除 ${sessionIds.length} 个会话`;
  });
}

main().catch(e => {
  fail('脚本执行异常', e);
}).finally(() => {
  console.log('\n========== 测试汇总 ==========');
  console.log(`总计: ${results.length}  通过: ${results.length - failures}  失败: ${failures}`);
  if (failures > 0) {
    console.log('失败项:');
    results.filter(r => !r.ok).forEach(r => console.log(' - ' + r.name + ': ' + r.detail));
  }
  process.exit(failures > 0 ? 1 : 0);
});