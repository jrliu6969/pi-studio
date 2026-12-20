#!/usr/bin/env node
/**
 * PI Studio 全功能实操回归脚本（真实模型 + 真实 Qdrant + 临时内存存储）。
 * 覆盖：静态页/Swagger/Actuator、鉴权用户、缓存额度、识花/拍照识别、多模态、
 * 知识库治理、RAG/统一问答（含流式与深度思考）、会话、反馈、评测、Agent。
 *
 * 用法：BASE_URL=http://localhost:18080 E2E_PASSWORD=<管理员密码> node scripts/e2e-full.mjs
 * 默认关闭鉴权（SECURITY_ENABLED=false），也可用 E2E_TOKEN 直接传入管理员 Token 或设置 SECURITY_ENABLED=true 开启鉴权；
 * 无论哪种模式都需提供 E2E_PASSWORD（即启动时 SECURITY_PASSWORD）以验证登录/用户管理步骤。
 */
import fs from 'node:fs';
import path from 'node:path';

const BASE = (process.env.BASE_URL || 'http://localhost:18080').replace(/\/$/, '');
const QDRANT = (process.env.QDRANT_URL || 'http://localhost:6333').replace(/\/$/, '');
const COLL = process.env.QDRANT_COLLECTION || 'pi_studio';
const TENANT = process.env.E2E_TENANT || ('full_e2e_' + Date.now().toString(36));
const IMAGE = process.env.TEST_IMAGE || path.resolve('target/test-flower.png');

const results = [];
let failures = 0;
const sessionIds = [];
let adminToken = '';
const E2E_USER = process.env.E2E_USER || 'admin';
const E2E_PASS = process.env.E2E_PASSWORD || process.env.SECURITY_PASSWORD || '';
let authToken = '';
let authMode = 'PERMISSIVE';
let authEnabled = false;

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
function check(cond, msg) { if (!cond) throw new Error(msg); }
async function step(name, fn) {
  const t0 = Date.now();
  try {
    const detail = await fn();
    ok(name, (detail ? String(detail) + ' ' : '') + `(${Date.now() - t0}ms)`);
    return detail;
  } catch (e) { fail(name, e); }
}

async function raw(method, p, opts = {}) {
  const headers = { ...(opts.headers || {}) };
  if (opts.token) headers['Authorization'] = 'Bearer ' + opts.token;
  else if (authToken && !opts.anonymous) headers['Authorization'] = 'Bearer ' + authToken;
  const init = { method, headers, signal: AbortSignal.timeout(opts.timeoutMs || 180000) };
  if (opts.json !== undefined) {
    headers['Content-Type'] = 'application/json';
    init.body = JSON.stringify(opts.json);
  } else if (opts.form) {
    init.body = opts.form;
  }
  const res = await fetch(BASE + p, init);
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch (e) { /* ignore */ }
  return { status: res.status, json, text, headers: res.headers };
}
async function api(method, p, opts = {}) {
  const r = await raw(method, p, opts);
  if (!r.json) throw new Error(`${method} ${p} 非 JSON: ${r.text.slice(0, 160)}`);
  if (r.status >= 400 || r.json.code !== 200) throw new Error(`${method} ${p} 失败: ${r.json.message || 'HTTP ' + r.status}`);
  return r.json.data;
}
function expectFail(r, code, contains) {
  check(r.json && r.json.code === code, `期望 code=${code}，实际 ${JSON.stringify(r.json).slice(0, 120)}`);
  if (contains) check((r.json.message || '').includes(contains), `期望提示包含「${contains}」，实际「${r.json.message}」`);
}
function fileForm(filePath, filename, fields = {}) {
  const fd = new FormData();
  const name = filename || path.basename(filePath);
  const ext = path.extname(name).toLowerCase();
  const type = ext === '.png' ? 'image/png'
    : (ext === '.jpg' || ext === '.jpeg') ? 'image/jpeg'
      : ext === '.webp' ? 'image/webp' : 'application/octet-stream';
  fd.append('file', new Blob([fs.readFileSync(filePath)], { type }), name);
  for (const [k, v] of Object.entries(fields)) fd.append(k, v);
  return fd;
}
function textForm(filename, text, fields = {}) {
  const fd = new FormData();
  fd.append('file', new Blob([Buffer.from(text, 'utf8')], { type: 'text/plain' }), filename);
  for (const [k, v] of Object.entries(fields)) fd.append(k, v);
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
async function postSSE(p, body, opts = {}) {
  const r = await raw('POST', p, { json: body, token: opts.token, timeoutMs: opts.timeoutMs || 300000 });
  if (!(r.headers.get('content-type') || '').includes('text/event-stream')) {
    throw new Error('预期 SSE，实际: ' + r.text.slice(0, 160));
  }
  const events = [];
  for (const line of r.text.split(/\r?\n/)) {
    if (!line.startsWith('data:')) continue;
    const payload = line.slice(5).trim();
    if (!payload) continue;
    try { events.push(JSON.parse(payload)); } catch (e) { /* ignore */ }
  }
  return events;
}
async function qdrantPoints(tenant) {
  const res = await fetch(`${QDRANT}/collections/${COLL}/points/scroll`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ limit: 200, with_payload: true,
      filter: { must: [{ key: 'organId', match: { value: tenant } }] } })
  });
  const json = await res.json();
  return json.result?.points || [];
}

async function main() {
  console.log(`\n== PI Studio 全功能实操回归 ==\n应用: ${BASE}\n租户: ${TENANT}\n图片: ${IMAGE}\n`);

  // ---------- 鉴权会话初始化（可用 E2E_TOKEN 或 E2E_USER/E2E_PASSWORD 登录） ----------
  await step('鉴权模式与会话初始化', async () => {
    authToken = process.env.E2E_TOKEN || '';
    const st = (await raw('GET', '/api/auth/status', { anonymous: true })).json?.data || {};
    authMode = st.mode || 'PERMISSIVE';
    authEnabled = st.enabled === true;
    if (authEnabled && !authToken) {
      if (!E2E_PASS) {
        throw new Error('服务已开启鉴权，请通过 E2E_PASSWORD（或 SECURITY_PASSWORD / E2E_TOKEN）提供管理员凭证');
      }
      const login = await api('POST', '/api/auth/login', { json: { username: E2E_USER, password: E2E_PASS } });
      authToken = login.token;
    }
    check(!authEnabled || authToken, '未能取得管理员 Token');
    return `mode=${authMode}` + (authToken ? `（已登录 ${E2E_USER}）` : '（免登录放行）');
  });

  // ---------- 静态页面 / Swagger / Actuator ----------
  await step('静态页面与安全默认', async () => {
    check((await raw('GET', '/')).text.includes('PI Studio'), '工作台首页异常');
    const consolePage = await raw('GET', '/console.html');
    check(consolePage.text.includes('反馈与评测'), '控制台页面异常');
    const swagger = await raw('GET', '/swagger-ui/index.html');
    check(swagger.status === 200 && swagger.text.includes('swagger'), 'Swagger 页面异常');
    const docsRaw = await raw('GET', '/v3/api-docs');
    const docs = docsRaw.json || {};
    check(docs.info?.title?.includes('PI Studio'), 'OpenAPI 标题异常');
    check(JSON.stringify(docs.paths || {}).includes('/chat/ask'), 'OpenAPI 缺少接口');
    const apiDocs = await api('GET', '/api-docs');
    check((apiDocs.groups || []).length > 0, 'api-docs 为空');
    return '工作台/控制台/Swagger/api-docs 正常';
  });

  await step('Actuator 健康与指标', async () => {
    const health = await raw('GET', '/actuator/health');
    check(health.json?.status === 'UP', '健康状态非 UP: ' + health.text.slice(0, 120));
    check(health.json.components?.modelRouter, '缺少 modelRouter 健康组件');
    const metrics = await raw('GET', '/actuator/metrics');
    const names = metrics.json?.names || [];
    check(names.includes('flower.cache.entries') || names.includes('jvm.memory.used'), '指标列表异常');
    return 'status=UP 指标数=' + names.length;
  });

  // ---------- 鉴权 / 用户 ----------
  await step('鉴权模式与登录/退出/用户管理', async () => {
    const status = await api('GET', '/api/auth/status');
    check(status.enabled === authEnabled, '鉴权开关读取不一致');
    check(!!E2E_PASS, '缺少管理员密码：请通过 E2E_PASSWORD / SECURITY_PASSWORD 提供后再验证登录');
    const wrong = await raw('POST', '/api/auth/login', { anonymous: true, json: { username: E2E_USER, password: 'wrong-password' } });
    expectFail(wrong, 401);
    const login = await api('POST', '/api/auth/login', { anonymous: true, json: { username: E2E_USER, password: E2E_PASS } });
    adminToken = login.token;
    check(adminToken && login.roles.includes('ROLE_ADMIN'), '管理员登录失败');
    const me = await api('GET', '/api/auth/me', { token: adminToken });
    check(me.username === 'admin', 'me 返回异常');

    // 创建/删除用户（ADMIN 权限）
    const created = await api('POST', '/api/auth/users', {
      token: adminToken, json: { username: 'e2e_user', password: 'e2e_pass123', roles: ['ROLE_USER'] }
    });
    check((created || '').includes('成功'), '创建用户失败');
    const users = await api('GET', '/api/auth/users', { token: adminToken });
    check((users.usernames || []).includes('e2e_user'), '用户列表缺少新用户');
    const userLogin = await api('POST', '/api/auth/login', { json: { username: 'e2e_user', password: 'e2e_pass123' } });
    check(userLogin.roles.includes('ROLE_USER'), '普通用户登录失败');

    // 普通用户创建用户应 403
    const denied = await raw('POST', '/api/auth/users', {
      token: userLogin.token, json: { username: 'forbid', password: '123456' }
    });
    check(denied.json && denied.json.code === 403, '越权创建用户应返回 403，实际 ' + JSON.stringify(denied.json).slice(0, 100));

    // 未登录访问用户列表：开启鉴权时被过滤器拦截返回 401；显式关闭鉴权时无管理员会话返回 403
    const anon = await raw('GET', '/api/auth/users', { anonymous: true });
    const anonExpected = authEnabled ? 401 : 403;
    check(anon.json && anon.json.code === anonExpected, `匿名访问用户列表应 ${anonExpected}，实际 ` + JSON.stringify(anon.json).slice(0, 100));

    // 退出登录：Token 立即失效
    const tempLogin = await api('POST', '/api/auth/login', { anonymous: true, json: { username: E2E_USER, password: E2E_PASS } });
    await api('POST', '/api/auth/logout', { token: tempLogin.token });
    const afterLogout = await raw('GET', '/api/auth/me', { token: tempLogin.token });
    check(afterLogout.json && afterLogout.json.code === 401, '退出后 Token 应失效');

    await api('DELETE', '/api/auth/users?username=e2e_user', { token: adminToken });
    const usersAfter = await api('GET', '/api/auth/users', { token: adminToken });
    check(!(usersAfter.usernames || []).includes('e2e_user'), '删除用户失败');
    return '登录/鉴权/用户增删/退出黑名单正常';
  });

  // ---------- 识花 / 拍照识别 / 多模态 ----------
  await step('识花：上传识别 / 缓存 / 参数校验 / 本地路径默认关闭', async () => {
    check(fs.existsSync(IMAGE), '测试图片不存在: ' + IMAGE);
    const r1 = await api('POST', '/flower/upload', { form: fileForm(IMAGE, 'flower.png') });
    check(typeof r1 === 'string' && r1.trim().length > 0, '识花结果为空');
    const stats1 = await api('GET', '/flower/cache/stats');
    check(stats1 >= 1, '识花缓存未写入');
    const r2 = await api('POST', '/flower/upload', { form: fileForm(IMAGE, 'flower.png') });
    check(r2 === r1, '缓存命中结果不一致');
    const stats2 = await api('GET', '/flower/cache/stats');
    check(stats2 === stats1, '缓存命中不应新增条目');

    const empty = await raw('POST', '/flower/upload', {
      form: fileForm(IMAGE, 'empty.png')
    });
    // 使用真正的空文件
    const emptyFd = new FormData();
    emptyFd.append('file', new Blob([]), 'empty.png');
    const emptyRes = await raw('POST', '/flower/upload', { form: emptyFd });
    expectFail(emptyRes, 400, '请选择');
    const badFd = new FormData();
    badFd.append('file', new Blob(['hello']), 'a.txt');
    const badRes = await raw('POST', '/flower/upload', { form: badFd });
    expectFail(badRes, 400, '只支持');

    // 本地路径识花默认关闭
    const pathRes = await raw('GET', '/flower/recognize?path=' + encodeURIComponent(IMAGE.replace(/\\/g, '/')));
    check(pathRes.json && pathRes.json.code !== 200, '本地路径识花默认应关闭: ' + JSON.stringify(pathRes.json).slice(0, 120));
    return `结果=${r1.slice(0, 20)} 缓存=${stats1}`;
  });

  await step('拍照识别：目录 / 花卉分支 / 缓存 / 非法参数', async () => {
    const catalog = await api('GET', '/recognition/catalog');
    check(catalog.length === 3 && catalog.some(d => d.key === 'animal'), '识别目录异常');
    const r1 = await api('POST', '/recognition/flower/species', { form: fileForm(IMAGE, 'flower.png') });
    check(r1.answer && r1.answer.trim().length > 0, '识别结果为空');
    check(r1.domain === 'flower' && r1.branch === 'species', '领域/分支回填异常');
    const r2 = await api('POST', '/recognition/flower/species', { form: fileForm(IMAGE, 'flower.png') });
    check(r2.cached === true, '第二次应命中缓存');
    const badDomain = await raw('POST', '/recognition/unknown/x', { form: fileForm(IMAGE, 'flower.png') });
    expectFail(badDomain, 400, '不支持');
    const badBranch = await raw('POST', '/recognition/flower/not_exists', { form: fileForm(IMAGE, 'flower.png') });
    expectFail(badBranch, 400, '不支持');
    return `结果长度=${r1.answer.length}`;
  });

  await step('多模态：场景 / 图片问答 / 多图诊断 / 识花联动', async () => {
    const scenes = await api('GET', '/multimodal/scenes');
    check(scenes.length === 3, '场景模板数量异常');
    const chat = await api('POST', '/multimodal/image-chat', {
      form: fileForm(IMAGE, 'flower.png', { scene: 'GENERAL', question: '图片里主要是什么颜色？' })
    });
    check(chat.answer && chat.answer.trim().length > 0, '图片问答为空');
    const diagFd = new FormData();
    diagFd.append('files', new Blob([fs.readFileSync(IMAGE)], { type: 'image/png' }), 'a.png');
    diagFd.append('files', new Blob([fs.readFileSync(IMAGE)], { type: 'image/png' }), 'b.png');
    diagFd.append('scene', 'DISEASE');
    diagFd.append('question', '这两张图有什么异常？');
    const diag = await api('POST', '/multimodal/diagnose', { form: diagFd });
    check(diag.imageCount === 2 && diag.answer.includes('2 张图片'), '多图诊断返回异常');
    const fr = await api('POST', '/multimodal/flower-rag', {
      form: fileForm(IMAGE, 'flower.png', { organId: TENANT })
    });
    check(fr.combinedAnswer && (fr.combinedAnswer.includes('识别结果') || fr.combinedAnswer.startsWith('识花未成功')),
      '识花联动返回异常: ' + JSON.stringify(fr).slice(0, 120));
    return `问答=${chat.answer.slice(0, 20)}`;
  });

  await step('花卉百科与语音状态', async () => {
    const speech = await api('GET', '/profile/speech/status');
    check(speech.browserAsr, '语音状态异常');
    const profile = await api('GET', '/profile/flower?name=' + encodeURIComponent('月季'));
    check(profile.name && profile.careTips, '百科卡片字段缺失');
    return `百科=${profile.name}`;
  });

  // ---------- 知识库治理 ----------
  let careDocId = null;
  await step('知识库：多分类入库 / 同名不同分类精确删除', async () => {
    // 入库三份不同分类文档
    const n1 = await api('POST', queryPath('/rag/advanced/ingest', { organId: TENANT, category: '养护手册' }), {
      form: textForm('care-full.txt', '月季养护手册：月季喜阳光，浇水见干见湿，定期施肥修剪。')
    });
    check(n1 > 0, '养护文档入库失败');
    // 同名不同分类的两份文档
    const dupA = await api('POST', queryPath('/rag/advanced/ingest', { organId: TENANT, category: '分类A' }), {
      form: textForm('same-name.txt', '分类A的独特资料：AlphaOnly 内容。')
    });
    check(dupA > 0, '分类A文档入库失败');
    const dupB = await api('POST', queryPath('/rag/advanced/ingest', { organId: TENANT, category: '分类B' }), {
      form: textForm('same-name.txt', '分类B的独特资料：BetaOnly 内容。')
    });
    check(dupB > 0, '分类B文档入库失败');
    // 异步入库
    const job = await api('POST', queryPath('/rag/ingest/async', { organId: TENANT, mode: 'advanced', category: '异步分类' }), {
      form: textForm('async-full.txt', '异步任务资料：GammaOnly 内容。')
    });
    let last = job;
    for (let i = 0; i < 60; i++) {
      if (last.status === 'SUCCESS' || last.status === 'FAILED') break;
      await new Promise(r => setTimeout(r, 500));
      last = await api('GET', '/rag/ingest/jobs/' + encodeURIComponent(job.jobId));
    }
    check(last.status === 'SUCCESS', '异步入库失败: ' + last.error);
    const jobs = await api('GET', '/rag/ingest/jobs');
    check(Array.isArray(jobs) && jobs.some(j => j.jobId === job.jobId), '任务列表缺少本次任务');

    const cats = await api('GET', '/knowledge/categories?organId=' + encodeURIComponent(TENANT));
    check(cats.totalDocuments === 4, '分类聚合文档数应为 4，实际 ' + cats.totalDocuments);
    const docsA = await api('GET', `/rag/docs?organId=${encodeURIComponent(TENANT)}&category=${encodeURIComponent('分类A')}&page=1&size=10`);
    check(docsA.total === 1, '分类A应有 1 篇文档');
    careDocId = docsA.documents[0].docId;
    await api('DELETE', `/rag/docs?docId=${encodeURIComponent(careDocId)}`);
    // 删除分类A后，分类B应保留
    const catsAfter = await api('GET', '/knowledge/categories?organId=' + encodeURIComponent(TENANT));
    const map = Object.fromEntries((catsAfter.categories || []).map(c => [c.category, c.documents]));
    check(!map['分类A'], '分类A删除后仍存在');
    check(map['分类B'] === 1, '同名不同分类删除误伤分类B');
    const points = await qdrantPoints(TENANT);
    check(points.some(p => p.payload?.category === '分类B'), '分类B向量丢失');
    // 重传同名同内容到分类A 验证去重指纹已清理
    const reA = await api('POST', queryPath('/rag/advanced/ingest', { organId: TENANT, category: '分类A' }), {
      form: textForm('same-name.txt', '分类A的独特资料：AlphaOnly 内容。')
    });
    check(reA > 0, '删除后重传分类A被去重跳过');
    return `分类=${JSON.stringify(map)}`;
  });

  // ---------- RAG / 统一问答 / 会话 ----------
  await step('RAG 基础 / 高级 / 流式 / RAG2 与分类过滤', async () => {
    const basic = await api('POST', `/rag/ask?question=${encodeURIComponent('怎么给植物浇水')}&organId=${encodeURIComponent(TENANT)}`);
    check(typeof basic === 'string' && basic.trim().length > 0, '基础 RAG 回答为空');

    const adv = await api('POST', queryPath('/rag/advanced/ask', {
      question: '月季怎么养护？', organId: TENANT, categories: ['养护手册']
    }), { json: [] });
    const advFiles = (adv.references || []).map(r => r.filename);
    check(advFiles.length > 0 && advFiles.every(f => f === 'care-full.txt'), '高级 RAG 分类过滤失效: ' + advFiles.join(','));
    check(adv.answer.trim().length > 0, '高级 RAG 回答为空');

    // 高级 RAG 原生 SSE 流式
    const advStream = await postSSE(queryPath('/rag/advanced/ask/stream', {
      question: '月季怎么养护？', organId: TENANT, categories: ['养护手册']
    }), []);
    check(advStream.some(f => f.references && f.references.length), '高级 RAG 流式缺少 references 帧');
    check(advStream.some(f => f.text), '高级 RAG 流式缺少文本帧');

    const v2 = await api('POST', queryPath('/rag/v2/ask', {
      question: 'AlphaOnly 是什么内容？', organId: TENANT, categories: ['分类A']
    }), { json: [] });
    check(v2.answer.trim().length > 0, 'RAG2 回答为空');
    check((v2.references || []).every(r => r.filename === 'same-name.txt'), 'RAG2 分类引用异常');

    const status = await api('GET', '/rag/v2/status');
    check(typeof status.bm25Docs === 'number', 'RAG2 状态异常');
    const reindexed = await api('POST', `/rag/v2/reindex?organId=${encodeURIComponent(TENANT)}`);
    check(reindexed > 0, 'RAG2 reindex 返回 0');
    return `基础=${basic.trim().slice(0, 15)} RAG2引用=${v2.references.length}`;
  });

  await step('统一问答：四模式非流式 + 流式 + 多轮会话', async () => {
    const basic = await api('POST', '/chat/ask', { json: { question: '你好', mode: 'basic' } });
    check(basic.answer.trim().length > 0, 'direct 回答为空');
    sessionIds.push(basic.sessionId);
    const adv = await api('POST', '/chat/ask', {
      json: { sessionId: basic.sessionId, question: '月季怎么养护？', mode: 'advanced', organId: TENANT, categories: ['养护手册'] }
    });
    check(adv.sessionId === basic.sessionId && adv.references.length > 0, '多轮/高级模式异常');
    const rag2 = await api('POST', '/chat/ask', {
      json: { question: 'AlphaOnly 是什么？', mode: 'rag2', organId: TENANT, categories: ['分类A'] }
    });
    check(rag2.answer.trim().length > 0, 'rag2 统一问答为空');
    sessionIds.push(rag2.sessionId);
    const deep = await api('POST', '/chat/ask', {
      json: { question: '月季浇水和施肥要注意什么？', mode: 'deep', organId: TENANT, categories: ['养护手册'] }
    });
    check(deep.answer.trim().length > 0 && deep.references.length > 0, 'deep 非流式问答异常');
    sessionIds.push(deep.sessionId);

    // SSE deep 流式 + 步骤持久化
    const events = await postSSE('/chat/stream', {
      question: '月季怎么养护？', mode: 'deep', organId: TENANT, categories: ['养护手册']
    });
    check(events[0]?.type === 'meta' && events[events.length - 1]?.type === 'done', 'deep 流式事件异常');
    const sid = events[0].sessionId; sessionIds.push(sid);
    const steps = events.filter(e => e.type === 'step');
    check(steps.some(e => e.step === 'verify' && e.status === 'done'), 'deep 缺少 verify 步骤');
    const conv = await api('GET', '/conversations/' + encodeURIComponent(sid));
    const assistant = (conv.messages || []).find(m => m.role === 'assistant');
    check(assistant && Array.isArray(assistant.steps) && assistant.steps.length > 0, 'deep 步骤未持久化');

    const list = await api('GET', '/conversations');
    check(list.some(c => c.id === sid), '会话列表缺少新会话');
    const renamed = await api('POST', `/conversations/${encodeURIComponent(sid)}/title`, { json: { title: 'E2E 重命名会话' } });
    check(renamed.title === 'E2E 重命名会话', '重命名失败');
    const temp = await api('POST', '/conversations', { json: { title: '临时会话' } });
    await api('DELETE', '/conversations/' + encodeURIComponent(temp.id));
    const missing = await raw('GET', '/conversations/' + encodeURIComponent(temp.id));
    check(missing.json && missing.json.code === 404, '删除会话后应 404');
    return `会话=${sid}`;
  });

  await step('参数校验与异常返回', async () => {
    const emptyQ = await raw('POST', '/chat/ask', { json: { question: '  ', mode: 'basic' } });
    expectFail(emptyQ, 400, '问题不能为空');
    const badMode = await raw('POST', '/chat/ask', { json: { question: 'hi', mode: 'unknown' } });
    expectFail(badMode, 400, '不支持');
    const badSession = await raw('POST', '/chat/ask', { json: { sessionId: 'no_such', question: 'hi', mode: 'basic' } });
    expectFail(badSession, 400, '会话不存在');
    const badOrg = await raw('POST', `/rag/ask?question=hi&organId=bad%20id!`);
    expectFail(badOrg, 400, '机构 ID');
  });

  // ---------- 反馈 / 评测 ----------
  await step('反馈提交 / 统计 / 明细 / 差评转评测候选', async () => {
    const before = await api('GET', '/feedback/stats');
    const down = await api('POST', '/feedback', {
      json: { question: 'GAMMA测试差评问题', answer: '测试回答', rating: 'down', mode: 'rag2', reason: 'e2e' }
    });
    check(down.id, '反馈未返回 id');
    await api('POST', '/feedback', { json: { question: '好评问题', answer: '好答案', rating: 'up', mode: 'advanced' } });
    const after = await api('GET', '/feedback/stats');
    check(after.total === before.total + 2, '反馈统计未增加');
    const list = await api('GET', '/feedback/list?limit=10');
    check(list.some(f => f.id === down.id), '反馈明细缺少记录');
    const candidates = await api('GET', '/eval/candidates?limit=10');
    check(candidates.some(c => c.question === 'GAMMA测试差评问题'), '差评未进入评测候选');
    return `差评候选=${candidates.length}`;
  });

  await step('质量评测：执行 / 最新报告', async () => {
    const report = await api('POST', '/eval/run', {
      json: {
        mode: 'rag2', organId: TENANT, categories: ['养护手册'], limit: 1,
        cases: [{ id: 'full1', question: '月季怎么养护？', expectKeyword: '月季' }]
      },
      timeoutMs: 180000
    });
    check(report.total === 1 && report.succeeded === 1, '评测执行异常');
    check(report.cases[0].retrievalHit === true, '评测检索命中异常');
    const latest = await api('GET', '/eval/latest');
    check(latest && latest.id === report.id, 'latest 报告不一致');
    return `耗时=${report.avgLatencyMs}ms`;
  });

  // ---------- Agent ----------
  await step('Agent 对话 / 会话记忆 / 流式 / 状态', async () => {
    const status = await api('GET', '/agent/status');
    check(status.enabled === true, 'Agent 未启用');
    const sessionId = 'e2e_agent_' + Date.now().toString(36);
    const chat = await api('POST', '/agent/chat', {
      json: { question: '请统计一下知识库里现在有多少篇文档？', sessionId }, timeoutMs: 180000
    });
    check(chat.answer && chat.answer.trim().length > 0, 'Agent 回答为空');
    const sessions = await api('GET', '/agent/sessions');
    check((sessions.sessions || []).some(s => s.sessionId === sessionId), 'Agent 会话未保存');
    const hist = await api('GET', '/agent/sessions/history?sessionId=' + encodeURIComponent(sessionId));
    check((hist.messages || []).length >= 2, 'Agent 会话历史异常');
    const streamEvents = await postSSE('/agent/chat/stream', { question: '用一句话回复：你好' });
    const streamText = streamEvents.map(e => e.text || '').join('');
    check(streamText.trim().length > 0, 'Agent 流式回答为空');
    await api('DELETE', '/agent/sessions?sessionId=' + encodeURIComponent(sessionId));
    const histAfter = await api('GET', '/agent/sessions/history?sessionId=' + encodeURIComponent(sessionId));
    check((histAfter.messages || []).length === 0, 'Agent 会话清理失败');
    return `工具调用=${(chat.toolCalls || []).length} 流式帧=${streamEvents.length}`;
  });

  // ---------- 缓存 / 额度 / 清理 ----------
  await step('缓存统计与清理', async () => {
    const stats = await api('GET', '/cache/stats');
    check(stats.imageCacheSize >= 0, '缓存统计异常');
    await api('DELETE', '/cache/clear');
    const statsAfter = await api('GET', '/cache/stats');
    check(statsAfter.imageCacheSize === 0 && statsAfter.answerCacheSize === 0, '缓存未清空');
    return 'OK';
  });

  await step('额度统计与重置', async () => {
    const today = await api('GET', '/usage/today');
    check(today.totalRequests > 0, '今日调用次数应大于 0');
    const status = await api('GET', '/usage/status');
    check(typeof status.usagePercent === 'number', '额度状态异常');
    await api('DELETE', '/usage/reset');
    const after = await api('GET', '/usage/today');
    check(after.totalRequests === 0, '重置后统计应为 0');
    return 'OK';
  });

  await step('清理知识库测试数据与会话', async () => {
    await api('DELETE', `/rag/advanced/documents?organId=${encodeURIComponent(TENANT)}`);
    const points = await qdrantPoints(TENANT);
    check(points.length === 0, '清理后 Qdrant 残留: ' + points.length);
    for (const id of sessionIds) {
      try { await api('DELETE', '/conversations/' + encodeURIComponent(id)); } catch (e) { /* ignore */ }
    }
    return `已清理 ${sessionIds.length} 个会话`;
  });
}

main().catch(e => fail('脚本执行异常', e)).finally(() => {
  console.log('\n========== 全功能测试汇总 ==========');
  console.log(`总计: ${results.length}  通过: ${results.length - failures}  失败: ${failures}`);
  if (failures > 0) {
    console.log('失败项:');
    results.filter(r => !r.ok).forEach(r => console.log(' - ' + r.name + ': ' + r.detail));
  }
  process.exit(failures > 0 ? 1 : 0);
});