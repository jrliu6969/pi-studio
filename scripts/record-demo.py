#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""录制 PI Studio 演示动图：提问 -> 流式回答 -> 展开引用。

使用项目真实前端 index.html / js/auth.js，在浏览器内按真实 SSE 协议注入
示例数据（与 samples/制度流程/差旅报销.md 对应），Playwright 驱动本机 Chrome
完成完整交互并逐帧捕获，最后用 ffmpeg 合成 MP4 与 GIF。不启动本地服务、
不修改项目源码、不需要模型 Key。

用法：
    pip install playwright imageio-ffmpeg
    python scripts/record-demo.py

输出：
    docs/images/demo.gif   960x600，约 52 秒，适合 README 首屏
    docs/images/demo.mp4   1280x800，同内容高清版
"""

from __future__ import annotations

import asyncio
import json
import subprocess
import time
from pathlib import Path

from playwright.async_api import async_playwright

ROOT = Path(__file__).resolve().parent.parent
FRONTEND = ROOT / "src" / "main" / "frontend"
IMAGES = ROOT / "docs" / "images"

TOTAL_SECONDS = 52.0
CAPTURE_FPS = 12
VIEWPORT = {"width": 1280, "height": 800}
CHROME_EXE = r"C:/Program Files/Google/Chrome/Application/chrome.exe"

QUESTION = "知识库里关于报销流程是怎么规定的？"

ANSWER = (
    "根据知识库中的《差旅报销.md》，报销流程与标准如下：\n\n"
    "- **出差前**：在 OA 系统提交出差申请，注明事由、地点和预计天数，经直属主管审批通过后方可出行【1】。\n"
    "- **出差期间**：妥善保管发票、行程单和支付凭证；发票抬头须与公司名称一致【1】。\n"
    "- **回来后 5 个工作日内**：在 OA「费用报销」中填写报销单，上传发票和行程单扫描件【1】。\n"
    "- **审批与打款**：部门负责人审批后流转至财务复核，审核通过后款项一般在 3 个工作日内打入工资卡【1】。\n\n"
    "报销标准方面：住宿一线城市每晚不超过 500 元、其他城市不超过 350 元；"
    "餐补每人每天 100 元，不再另行报销餐费发票；市内交通实报实销，需提供正规发票【2】。"
)

REFERENCES = [
    {
        "filename": "差旅报销.md",
        "page": 1,
        "source": "制度流程",
        "relevance": 0.94,
        "content": (
            "出差结束后 5 个工作日内，在 OA「费用报销」中填写报销单，上传发票和行程单扫描件。"
            "部门负责人审批后流转至财务复核；财务审核通过后，款项一般在 3 个工作日内打入工资卡。"
        ),
    },
    {
        "filename": "差旅报销.md",
        "page": 2,
        "source": "制度流程",
        "relevance": 0.88,
        "content": (
            "住宿：一线城市每晚不超过 500 元，其他城市不超过 350 元，超标部分需部门负责人书面说明。"
            "餐补：按出差自然日计算，每人每天 100 元，不再另行报销餐费发票。"
        ),
    },
]

CATEGORIES = [
    {"category": "制度流程", "documents": 2},
    {"category": "养护手册", "documents": 1},
]

# 在页面中注入 fetch 拦截：静态接口即时返回，/chat/stream 由事件队列按时间推送 SSE
INIT_SCRIPT = r"""
(() => {
  const origFetch = window.fetch;
  const json = (data) => new Response(JSON.stringify({code: 200, data}),
    {status: 200, headers: {'Content-Type': 'application/json; charset=utf-8'}});
  window.fetch = async (input, init) => {
    const url = typeof input === 'string' ? input : (input && input.url) || '';
    const path = url.split('?')[0];
    if (path.endsWith('/api/auth/status')) return json({enabled: false, authenticated: false});
    if (path.endsWith('/flower/health')) return json({status: 'ok'});
    if (path.endsWith('/system/readiness')) return json({modelConfigured: true});
    if (path.endsWith('/conversations')) return json(window.__demoConv ? [{
      id: 'demo-session-01', title: '差旅报销流程', lastMessage: window.__demoQuestion || '',
      messages: []
    }] : []);
    if (path.endsWith('/knowledge/categories')) return json({categories: window.__demoCategories || []});
    if (path.endsWith('/chat/stream')) {
      const enc = new TextEncoder();
      const events = window.__demoEvents || [];
      return new Response(new ReadableStream({
        async start(c) {
          for (const ev of events) {
            if (ev.delay) await new Promise(r => setTimeout(r, ev.delay));
            c.enqueue(enc.encode('data: ' + JSON.stringify(ev.data) + '\n\n'));
          }
          c.close();
        }
      }), {status: 200, headers: {'Content-Type': 'text/event-stream; charset=utf-8'}});
    }
    return origFetch(input, init);
  };

  // 录制用柔和鼠标指针，便于看清点击与展开动作
  const cursor = document.createElement('div');
  cursor.style.cssText = 'position:fixed;z-index:99999;pointer-events:none;width:18px;height:18px;'
    + 'left:0;top:0;transform:translate(-2px,-2px);opacity:0;transition:opacity .2s;'
    + 'filter:drop-shadow(0 1px 2px rgba(0,0,0,.25));';
  cursor.innerHTML = '<svg viewBox="0 0 24 24" width="18" height="18"><path d="M4 2l14 9-6.5 1.2L9 19z" '
    + 'fill="#3a3028" stroke="#fff" stroke-width="1.4" stroke-linejoin="round"/></svg>';
  document.addEventListener('DOMContentLoaded', () => {
    document.body.appendChild(cursor);
    document.addEventListener('mousemove', e => {
      cursor.style.left = e.clientX + 'px';
      cursor.style.top = e.clientY + 'px';
      cursor.style.opacity = '1';
    });
  });
})();
"""


def build_events() -> list[dict]:
    """按真实 SSE 事件顺序与时间节奏生成流式数据。"""
    events = [
        {
            "delay": 0,
            "data": {
                "type": "meta",
                "sessionId": "demo-session-01",
                "messageId": "demo-msg-01",
                "mode": "advanced",
                "title": "差旅报销流程",
            },
        },
        {
            "delay": 650,
            "data": {
                "type": "step",
                "step": "retrieve",
                "title": "检索知识库",
                "status": "running",
                "detail": "在「全部资料」中查找相关片段",
            },
        },
        {
            "delay": 1200,
            "data": {
                "type": "step",
                "step": "retrieve",
                "title": "检索知识库",
                "status": "done",
                "detail": "命中 2 份资料，正在组织答案",
            },
        },
        {"delay": 550, "data": {"type": "references", "references": REFERENCES}},
    ]
    chunks = [ANSWER[i : i + 2] for i in range(0, len(ANSWER), 2)]
    interval = 22500 / max(len(chunks), 1)
    events.append({"delay": 800, "data": {"type": "delta", "text": chunks[0]}})
    for chunk in chunks[1:]:
        extra = 140 if chunk.rstrip().endswith(("。", "：", "【1】", "【2】")) else 0
        events.append({"delay": round(interval + extra), "data": {"type": "delta", "text": chunk}})
    events.append(
        {
            "delay": 450,
            "data": {
                "type": "done",
                "sessionId": "demo-session-01",
                "messageId": "demo-msg-01",
                "mode": "advanced",
            },
        }
    )
    return events


async def wait_until(t0: float, at: float):
    remain = t0 + at - time.monotonic()
    if remain > 0:
        await asyncio.sleep(remain)


async def drive_interaction(page, t0: float):
    input_box = page.locator("#input")
    send_btn = page.locator("#sendBtn")

    # 首屏静置，鼠标缓缓移向输入框
    await page.mouse.move(980, 520)
    await wait_until(t0, 1.6)
    await page.mouse.move(760, 600, steps=12)
    await wait_until(t0, 2.8)

    # 逐字输入问题
    for i, ch in enumerate(QUESTION):
        await input_box.type(ch, delay=0)
        await wait_until(t0, 2.8 + (i + 1) * 0.38)
    await wait_until(t0, 11.0)

    # 布置流式事件并点击发送
    await page.evaluate(
        """([events, question, categories]) => {
          window.__demoEvents = events;
          window.__demoQuestion = question;
          window.__demoConv = false;
          window.__demoCategories = categories;
          setTimeout(() => { window.__demoConv = true; }, 26500);
        }""",
        [build_events(), QUESTION, CATEGORIES],
    )
    await send_btn.click()
    await wait_until(t0, 39.2)

    # 展开「参考了 2 份资料」
    summary = page.locator("details.refs summary").first
    await summary.scroll_into_view_if_needed()
    await summary.click()
    await wait_until(t0, 40.4)

    # 平滑滚动，让引用详情完整露出
    for _ in range(4):
        await page.mouse.wheel(0, 180)
        await asyncio.sleep(0.35)
    await wait_until(t0, 43.0)

    # 鼠标移到引用区域，停留展示
    await page.mouse.move(700, 470, steps=10)
    await wait_until(t0, 46.5)
    await page.mouse.move(830, 520, steps=10)
    await wait_until(t0, TOTAL_SECONDS)


async def record(page, ffmpeg_exe: str, mp4_path: Path):
    cmd = [
        ffmpeg_exe,
        "-y",
        "-loglevel",
        "error",
        "-f",
        "image2pipe",
        "-vcodec",
        "png",
        "-framerate",
        str(CAPTURE_FPS),
        "-i",
        "-",
        "-c:v",
        "libx264",
        "-pix_fmt",
        "yuv420p",
        "-crf",
        "19",
        "-movflags",
        "+faststart",
        str(mp4_path),
    ]
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, stderr=subprocess.PIPE)
    t0 = time.monotonic()
    frames = int(TOTAL_SECONDS * CAPTURE_FPS)
    for i in range(frames):
        await wait_until(t0, i / CAPTURE_FPS)
        png = await page.screenshot(type="png")
        proc.stdin.write(png)
        if i % 60 == 0:
            print(f"  captured {i}/{frames} frames ({i / CAPTURE_FPS:.1f}s)", flush=True)
    proc.stdin.close()
    err = proc.stderr.read().decode("utf-8", "replace")
    code = proc.wait()
    if code != 0:
        raise RuntimeError(f"ffmpeg 编码 MP4 失败：{err}")


def make_gif(ffmpeg_exe: str, mp4_path: Path, gif_path: Path):
    vf = (
        "fps=10,scale=960:-1:flags=lanczos,"
        "split[s0][s1];[s0]palettegen=max_colors=192:stats_mode=diff[p];"
        "[s1][p]paletteuse=dither=bayer:bayer_scale=3:diff_mode=rectangle"
    )
    cmd = [
        ffmpeg_exe,
        "-y",
        "-loglevel",
        "error",
        "-i",
        str(mp4_path),
        "-vf",
        vf,
        "-loop",
        "0",
        str(gif_path),
    ]
    res = subprocess.run(cmd, capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(f"ffmpeg 生成 GIF 失败：{res.stderr}")


async def main():
    import imageio_ffmpeg

    ffmpeg_exe = imageio_ffmpeg.get_ffmpeg_exe()
    auth_js = (FRONTEND / "js" / "auth.js").read_bytes()
    index_uri = (FRONTEND / "index.html").as_uri()
    mp4_path = IMAGES / "demo.mp4"
    gif_path = IMAGES / "demo.gif"

    print(f"打开真实前端：{index_uri}", flush=True)
    async with async_playwright() as p:
        browser = await p.chromium.launch(
            executable_path=CHROME_EXE,
            headless=True,
            args=["--disable-gpu", "--hide-scrollbars"],
        )
        page = await browser.new_page(viewport=VIEWPORT, device_scale_factor=1)
        await page.add_init_script(INIT_SCRIPT)
        await page.route(
            "**/js/auth.js",
            lambda route: route.fulfill(
                status=200, body=auth_js, content_type="application/javascript; charset=utf-8"
            ),
        )
        await page.goto(index_uri)
        await page.wait_for_selector("#input")
        # 录制时确保 hidden 属性生效（流式期间只显示「停止生成」按钮）
        await page.add_style_tag(content="[hidden]{display:none!important}")
        await asyncio.sleep(0.6)

        t0 = time.monotonic()
        interaction = asyncio.create_task(drive_interaction(page, t0))
        await record(page, ffmpeg_exe, mp4_path)
        await interaction

        refs_open = await page.locator("details.refs").first.evaluate("el => el.open")
        answer_len = len(await page.locator(".msg.assistant .answer").first.inner_text())
        print(f"录制完成：引用展开={refs_open}，回答字数={answer_len}", flush=True)
        await browser.close()

    print("正在生成 GIF...", flush=True)
    make_gif(ffmpeg_exe, mp4_path, gif_path)
    print(f"MP4: {mp4_path} ({mp4_path.stat().st_size / 1024 / 1024:.2f} MB)")
    print(f"GIF: {gif_path} ({gif_path.stat().st_size / 1024 / 1024:.2f} MB)")


if __name__ == "__main__":
    asyncio.run(main())
