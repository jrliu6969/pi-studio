/*
 * PI Studio 共享登录门禁。
 * 开启鉴权（SECURITY_ENABLED=true 或 prod profile）后，工作台/任务页在未登录时弹出登录框；登录成功把 Token 存入 localStorage
 * （键名与 console.html 一致：pimode_auth_token），后续请求由各页面 apiHeaders 自动携带。
 */
(function () {
  const TOKEN_KEY = 'pimode_auth_token';
  const STYLE_ID = 'pi-auth-style';
  let gate = null;
  let base = '';
  let onAuthed = null;

  function token() {
    return localStorage.getItem(TOKEN_KEY) || '';
  }

  function setToken(value) {
    if (value) localStorage.setItem(TOKEN_KEY, value);
  }

  function clearToken() {
    localStorage.removeItem(TOKEN_KEY);
  }

  function headers(extra) {
    const h = new Headers(extra || {});
    const t = token();
    if (t && !h.has('Authorization')) h.set('Authorization', 'Bearer ' + t);
    return h;
  }

  function injectStyle() {
    if (document.getElementById(STYLE_ID)) return;
    const style = document.createElement('style');
    style.id = STYLE_ID;
    style.textContent = `
.pi-auth-gate{position:fixed;inset:0;z-index:300;display:none;place-items:center;padding:24px;
  background:rgba(44,42,37,.46);backdrop-filter:blur(5px);-webkit-backdrop-filter:blur(5px)}
.pi-auth-gate.show{display:grid}
.pi-auth-card{width:min(390px,100%);box-sizing:border-box;background:#fffdf8;color:#2c2a25;
  border:1px solid rgba(76,66,50,.16);border-radius:18px;padding:26px 26px 22px;
  box-shadow:0 26px 64px -26px rgba(44,42,37,.6);
  font-family:-apple-system,BlinkMacSystemFont,"PingFang SC","Hiragino Sans GB","Microsoft YaHei",system-ui,sans-serif;
  font-size:14px;line-height:1.6}
.pi-auth-head{display:flex;align-items:center;gap:11px;margin-bottom:14px}
.pi-auth-logo{width:38px;height:38px;border-radius:12px;background:#e3ede3;color:#56745a;
  display:grid;place-items:center;border:1px solid rgba(86,116,90,.25);flex:0 0 38px}
.pi-auth-logo svg{width:21px;height:21px}
.pi-auth-title{font-family:"Noto Serif SC","Songti SC","STSong",Georgia,"Times New Roman",serif;
  font-size:18px;font-weight:700;letter-spacing:.4px}
.pi-auth-sub{font-size:12.5px;color:#8a8274;margin:2px 0 0}
.pi-auth-field{display:block;margin-top:13px}
.pi-auth-field span{display:block;font-size:12px;color:#555045;margin-bottom:5px;font-weight:600}
.pi-auth-field input{width:100%;box-sizing:border-box;border:1px solid rgba(76,66,50,.24);
  border-radius:10px;padding:10px 12px;font:inherit;font-size:14px;background:#f4efe4;color:#2c2a25;outline:none}
.pi-auth-field input:focus{border-color:#bf6446;background:#fffdf8}
.pi-auth-err{min-height:19px;margin:8px 0 2px;font-size:12.5px;color:#b4473c}
.pi-auth-btn{width:100%;border:0;border-radius:10px;padding:11px 16px;font:inherit;font-size:14px;
  font-weight:600;background:#bf6446;color:#fff;cursor:pointer;transition:opacity .15s,transform .1s}
.pi-auth-btn:hover{opacity:.92}
.pi-auth-btn:active{transform:translateY(1px)}
.pi-auth-btn:disabled{opacity:.55;cursor:not-allowed}
.pi-auth-hint{margin-top:13px;font-size:11.5px;line-height:1.65;color:#8a8274}
.pi-auth-hint code{background:#ece5d7;border-radius:4px;padding:1px 5px;font-size:11px;
  font-family:ui-monospace,Menlo,Consolas,monospace}
.pi-auth-logout{margin-left:8px;border:1px solid rgba(76,66,50,.22);background:transparent;
  color:#555045;border-radius:8px;padding:2px 9px;font:inherit;font-size:11.5px;cursor:pointer}
.pi-auth-logout:hover{background:rgba(76,66,50,.07)}`;
    document.head.appendChild(style);
  }

  async function login(username, password) {
    const res = await fetch(base + '/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: username, password: password })
    });
    let json;
    try {
      json = await res.json();
    } catch (e) {
      throw new Error('登录响应异常（HTTP ' + res.status + '）');
    }
    if (!res.ok || json.code !== 200) {
      throw new Error(json.message || '用户名或密码错误');
    }
    setToken(json.data.token);
    return json.data;
  }

  function buildGate() {
    if (gate) return gate;
    injectStyle();
    gate = document.createElement('div');
    gate.className = 'pi-auth-gate';
    gate.id = 'piAuthGate';
    gate.setAttribute('role', 'dialog');
    gate.setAttribute('aria-modal', 'true');
    gate.setAttribute('aria-label', '登录 PI Studio');
    gate.innerHTML = `
      <form class="pi-auth-card" id="piAuthForm">
        <div class="pi-auth-head">
          <div class="pi-auth-logo" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 21c0-7 3-12 8-15-1 8-4 12-8 15Z"/><path d="M12 21C9 15 6 12 3 10c1 7 4 10 9 11Z"/><path d="M12 21v-5"/></svg>
          </div>
          <div>
            <div class="pi-auth-title">登录 PI Studio</div>
            <div class="pi-auth-sub" id="piAuthSub">当前服务已开启登录鉴权，请输入账号密码继续。</div>
          </div>
        </div>
        <label class="pi-auth-field"><span>用户名</span>
          <input id="piAuthUser" name="username" autocomplete="username" value="admin" required>
        </label>
        <label class="pi-auth-field"><span>密码</span>
          <input id="piAuthPass" name="password" type="password" autocomplete="current-password" required>
        </label>
        <div class="pi-auth-err" id="piAuthErr" role="alert"></div>
        <button class="pi-auth-btn" id="piAuthSubmit" type="submit">登录</button>
        <div class="pi-auth-hint">首次启动的随机管理员密码只在服务端日志中打印一次；也可通过环境变量 <code>SECURITY_PASSWORD</code> 指定固定密码。</div>
      </form>`;
    document.body.appendChild(gate);
    gate.querySelector('#piAuthForm').addEventListener('submit', async function (event) {
      event.preventDefault();
      const userInput = gate.querySelector('#piAuthUser');
      const passInput = gate.querySelector('#piAuthPass');
      const errBox = gate.querySelector('#piAuthErr');
      const submitBtn = gate.querySelector('#piAuthSubmit');
      const username = userInput.value.trim();
      const password = passInput.value;
      errBox.textContent = '';
      if (!username || !password) {
        errBox.textContent = '请输入用户名和密码';
        return;
      }
      submitBtn.disabled = true;
      submitBtn.textContent = '登录中…';
      try {
        await login(username, password);
        errBox.textContent = '';
        hide();
        if (onAuthed) onAuthed();
      } catch (error) {
        errBox.textContent = error.message || '登录失败，请稍后重试';
        submitBtn.disabled = false;
        submitBtn.textContent = '登录';
        passInput.focus();
        passInput.select();
      }
    });
    return gate;
  }

  function show(message) {
    const g = buildGate();
    if (message) g.querySelector('#piAuthSub').textContent = message;
    g.classList.add('show');
    setTimeout(function () {
      const pass = g.querySelector('#piAuthPass');
      if (pass) pass.focus();
    }, 40);
  }

  function hide() {
    if (gate) gate.classList.remove('show');
  }

  async function status() {
    const requestHeaders = token() ? { Authorization: 'Bearer ' + token() } : {};
    const res = await fetch(base + '/api/auth/status', { headers: requestHeaders });
    if (res.status === 401) {
      // Token 过期 / 被吊销 / 签名不符（如服务重启换了随机密钥）：清理后按未登录处理
      clearToken();
      const retry = await fetch(base + '/api/auth/status');
      const retryJson = await retry.json();
      return retryJson.data || { enabled: true, authenticated: false };
    }
    const json = await res.json();
    return json.data || { enabled: true, authenticated: false };
  }

  function mountLogout() {
    const host = document.querySelector('.top-right');
    if (!host || document.getElementById('piLogoutBtn')) return;
    const btn = document.createElement('button');
    btn.id = 'piLogoutBtn';
    btn.type = 'button';
    btn.className = 'pi-auth-logout';
    btn.textContent = '退出登录';
    btn.title = '退出当前账号';
    btn.addEventListener('click', async function () {
      try {
        await fetch(base + '/api/auth/logout', { method: 'POST', headers: headers() });
      } catch (e) { /* 网络不可用也继续本地清理 */ }
      clearToken();
      location.reload();
    });
    host.appendChild(btn);
  }

  /**
   * 页面初始化时调用：未开启鉴权或已登录返回状态并放行；否则弹出登录框。
   * @returns {Promise<{enabled:boolean, authenticated:boolean, offline?:boolean}>}
   */
  async function ensure(apiBase, options) {
    base = apiBase || base;
    onAuthed = (options && options.onAuthed) || function () { location.reload(); };
    let st;
    try {
      st = await status();
    } catch (e) {
      // 服务未启动/网络不可达：不弹登录框，让页面按原有离线提示处理
      return { enabled: false, authenticated: false, offline: true };
    }
    if (!st.enabled) {
      hide();
      return st;
    }
    if (st.authenticated) {
      hide();
      mountLogout();
      return st;
    }
    show('当前服务已开启登录鉴权，请输入账号密码继续。');
    return st;
  }

  /** 任意业务请求遇到 401 时调用：清理本地 Token 并弹出登录框。 */
  function onUnauthorized() {
    clearToken();
    show('登录已失效，请重新登录后继续。');
  }

  window.PIAuth = {
    token: token,
    headers: headers,
    ensure: ensure,
    onUnauthorized: onUnauthorized,
    clearToken: clearToken
  };
})();
