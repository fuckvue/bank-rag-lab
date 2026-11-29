const state = {
    sessionId: 'web-' + Math.random().toString(36).slice(2, 10),
    busy: false,
    stats: null,
    evalLoaded: false,
};

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

function esc(value) {
    return String(value ?? '').replace(/[&<>"']/g, ch => ({
        '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    }[ch]));
}

function nl2br(value) {
    return esc(value).replace(/\n/g, '<br>');
}

function num(value) {
    const n = Number(value);
    return Number.isFinite(n) ? n.toLocaleString('zh-CN') : '--';
}

function pct(value) {
    const n = Number(value);
    return Number.isFinite(n) ? n.toFixed(1) + '%' : '--';
}

function toast(message, isError = false) {
    const el = $('#toast');
    el.textContent = message;
    el.style.background = isError ? '#7a271a' : '#0b2545';
    el.classList.add('show');
    clearTimeout(el._timer);
    el._timer = setTimeout(() => el.classList.remove('show'), 2800);
}

async function api(path, options = {}) {
    const opts = { ...options };
    opts.headers = { ...(options.headers || {}) };
    if (opts.body && !(opts.body instanceof FormData)) {
        opts.headers['Content-Type'] = 'application/json; charset=utf-8';
    }
    const res = await fetch(path, opts);
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch { data = text; }
    if (!res.ok) {
        const msg = data && typeof data === 'object' ? (data.error || data.message || JSON.stringify(data)) : (text || res.statusText);
        throw new Error(msg);
    }
    return data;
}

/* ---------------- 导航 ---------------- */
function switchView(name) {
    if (!name || !document.getElementById('view-' + name)) name = 'chat';
    $$('.nav-item').forEach(b => b.classList.toggle('active', b.dataset.view === name));
    $$('.view').forEach(v => v.classList.toggle('active', v.id === 'view-' + name));
    if (location.hash !== '#' + name) history.replaceState(null, '', '#' + name);
    if (name === 'data' && !$('#dq-panel').dataset.loaded) loadDataQuality();
    if (name === 'eval') loadEval();
    if (name === 'kb') loadKb();
    if (name === 'rtf') loadRtf();
    if (name === 'chat') setTimeout(() => $('#chat-input')?.focus(), 50);
}

$$('.nav-item').forEach(btn => btn.addEventListener('click', () => switchView(btn.dataset.view)));
window.addEventListener('hashchange', () => switchView(location.hash.replace('#', '')));

/* ---------------- 统计 ---------------- */
async function loadStats() {
    try {
        const stats = await api('/api/admin/stats');
        state.stats = stats;
        $('#hero-docs').textContent = num(stats.documents);
        $('#hero-chunks').textContent = num(stats.chunks);
        const latest = stats.latestEval || {};
        $('#hero-eval').textContent = latest.recallAtK != null ? pct(latest.recallAtK * 100) : '--';
        $('#status-text').textContent = '服务在线';
        $('.dot').classList.add('ok');
        const llm = !!stats.llmEnabled;
        $('#llm-pill').textContent = llm ? '大模型生成' : '离线抽取';
        $('#llm-hint').textContent = llm
            ? '已启用 Spring AI + OpenAI 兼容模型；回答由模型基于检索片段生成，并保留引用。'
            : '未配置大模型 Key 时，回答由制度原文抽取并引用；配置 LLM_ENABLED 与 LLM_API_KEY 后自动切换。';
        return stats;
    } catch (e) {
        $('#status-text').textContent = '服务异常';
        $('.dot').classList.add('bad');
        toast(e.message, true);
        return null;
    }
}

/* ---------------- 问答 ---------------- */
const messages = $('#messages');

function appendMessage(role, html) {
    const wrap = document.createElement('div');
    wrap.className = 'msg ' + role;
    wrap.innerHTML = html;
    messages.appendChild(wrap);
    messages.scrollTop = messages.scrollHeight;
    return wrap;
}

function modeLabel(mode) {
    const map = {
        llm: ['大模型生成', 'ok'],
        extractive: ['离线抽取', 'info'],
        'extractive-fallback': ['降级抽取', 'warn'],
        cache: ['缓存命中', 'ok'],
        'no-context': ['未命中', 'bad'],
    };
    return map[mode] || [mode || '未知', 'info'];
}

function renderCitations(citations) {
    if (!citations || !citations.length) return '';
    return '<div class="citations">' + citations.map(c => `
        <details class="citation">
            <summary><span class="num">${c.index}</span>${esc(c.title)}${c.heading ? ' · ' + esc(c.heading) : ''}</summary>
            <div class="body">
                ${esc(c.snippet)}
                <div class="src">来源：${esc(c.docId)}${c.effectiveDate ? ' · 生效 ' + esc(c.effectiveDate) : ''} · 相关度 ${Number(c.score).toFixed(2)}</div>
            </div>
        </details>`).join('') + '</div>';
}

function renderAnswer(data) {
    const [label, cls] = modeLabel(data.mode);
    const retrieval = data.retrieval || {};
    const meta = [];
    meta.push(`<span>${label}</span>`);
    meta.push(`<span>${data.latencyMs} ms</span>`);
    if (retrieval.bm25Count != null) meta.push(`<span>BM25 ${retrieval.bm25Count}</span>`);
    if (retrieval.knnCount != null) meta.push(`<span>向量 ${retrieval.knnCount}</span>`);
    if (retrieval.domain) meta.push(`<span>领域：${esc(retrieval.domain)}</span>`);
    if (data.cached) meta.push('<span>缓存命中</span>');
    const feedback = data.chatId ? `
        <div class="feedback" data-chat="${data.chatId}">
            <button class="fb-up" data-rating="1">有用</button>
            <button class="fb-down" data-rating="-1">没帮助</button>
        </div>` : '';
    return `
        <div class="avatar">AI</div>
        <div class="bubble">
            <div class="bubble-head">制度助手 <span class="tag" style="background:${cls === 'bad' ? '#b42318' : cls === 'warn' ? '#b54708' : '#0f766e'}">${label}</span></div>
            <p>${nl2br(data.answer)}</p>
            ${renderCitations(data.citations)}
            <div class="meta-line">${meta.join('')}</div>
            ${feedback}
        </div>`;
}

async function sendQuestion(question) {
    if (state.busy) return;
    question = (question || '').trim();
    if (!question) return;
    state.busy = true;
    $('#send-btn').disabled = true;
    $('#chat-status').textContent = '检索中…';

    appendMessage('user', `<div class="avatar">你</div><div class="bubble"><p>${nl2br(question)}</p></div>`);
    const typing = appendMessage('assistant', `
        <div class="avatar">AI</div>
        <div class="bubble"><div class="bubble-head">制度助手</div><p class="muted">正在检索制度原文…</p></div>`);

    try {
        const data = await api('/api/chat', {
            method: 'POST',
            body: JSON.stringify({ question, sessionId: state.sessionId, topK: 5 }),
        });
        typing.remove();
        appendMessage('assistant', renderAnswer(data));
        $('#chat-status').textContent = '';
        loadStats();
    } catch (e) {
        typing.remove();
        appendMessage('assistant', `
            <div class="avatar">AI</div>
            <div class="bubble"><div class="bubble-head">制度助手</div>
            <p style="color:#b42318">请求失败：${esc(e.message)}</p>
            <p class="muted">请确认 Docker 服务已启动，或稍后重试。</p></div>`);
        $('#chat-status').textContent = '请求失败';
    } finally {
        state.busy = false;
        $('#send-btn').disabled = false;
        $('#chat-input').focus();
    }
}

$('#chat-form').addEventListener('submit', e => {
    e.preventDefault();
    const input = $('#chat-input');
    const q = input.value;
    input.value = '';
    input.style.height = 'auto';
    sendQuestion(q);
});

$('#chat-input').addEventListener('keydown', e => {
    if (e.key === 'Enter' && !e.shiftKey) {
        e.preventDefault();
        $('#chat-form').requestSubmit();
    }
});

$('#chat-input').addEventListener('input', e => {
    e.target.style.height = 'auto';
    e.target.style.height = Math.min(120, e.target.scrollHeight) + 'px';
});

$$('.suggest').forEach(btn => btn.addEventListener('click', () => {
    $('#chat-input').value = btn.dataset.q;
    sendQuestion(btn.dataset.q);
}));

messages.addEventListener('click', async e => {
    const btn = e.target.closest('.feedback button');
    if (!btn) return;
    const box = btn.closest('.feedback');
    const chatId = Number(box.dataset.chat);
    const rating = Number(btn.dataset.rating);
    try {
        await api('/api/feedback', {
            method: 'POST',
            body: JSON.stringify({ chatId, rating, comment: '' }),
        });
        box.querySelectorAll('button').forEach(b => { b.disabled = true; b.classList.remove('done'); });
        btn.classList.add('done');
        toast(rating > 0 ? '感谢反馈：已记为有用' : '已记录，我们会把它加入 bad case 复盘');
        loadStats();
    } catch (err) {
        toast(err.message, true);
    }
});

/* ---------------- 数据质量 ---------------- */
function dqTableBlock(title, meta, rows) {
    const body = Array.isArray(rows) ? rows.join('') : rows;
    const nin = meta.docs_in ?? meta.rows_in;
    const nout = meta.docs_out ?? meta.rows_out;
    const unit = meta.docs_in != null ? '篇' : '行';
    return `
        <div class="dq-block">
            <h4>${title}<span>${num(nin)} → ${num(nout)} ${unit}</span></h4>
            <div class="kv">${body}</div>
        </div>`;
}

function missingRows(before, after, keys) {
    const afterKey = { id_card: 'id_card_masked', phone: 'phone_masked', card_no: 'card_masked' };
    return keys.map(k => {
        const b = before?.[k];
        const a = after?.[afterKey[k] || k];
        if (b == null && a == null) return '';
        return `<div class="k">${esc(k)} 空值率</div><div class="v">${pct(b)} → ${pct(a)}</div>`;
    }).join('');
}

async function loadDataQuality() {
    const panel = $('#dq-panel');
    panel.dataset.loaded = '1';
    panel.innerHTML = '<div class="empty">正在读取质量报告…</div>';
    try {
        const report = await api('/api/admin/data-quality');
        if (!report.available) {
            panel.innerHTML = `<div class="empty">${esc(report.message || '暂无报告')}</div>`;
            return;
        }
        renderDataQuality(report);
    } catch (e) {
        panel.innerHTML = `<div class="empty">读取失败：${esc(e.message)}</div>`;
    }
}

function renderDataQuality(report) {
    const s = report.summary || {};
    const c = report.tables?.customers || {};
    const t = report.tables?.transactions || {};
    const f = report.tables?.faq || {};
    const d = report.tables?.documents || {};

    $('#dq-summary').innerHTML = `
        <div class="stat-card"><div class="label">输入总行数</div><div class="value">${num(s.rows_in)}</div><div class="sub">原始脏数据</div></div>
        <div class="stat-card accent"><div class="label">清洗后行数</div><div class="value">${num(s.rows_out)}</div><div class="sub">可进入下游分析</div></div>
        <div class="stat-card warn"><div class="label">处理问题</div><div class="value">${num(s.issues_fixed)}</div><div class="sub">重复 / 空答案 / 主键缺失</div></div>
        <div class="stat-card"><div class="label">脱敏 PII 字段</div><div class="value">${num(s.pii_masked)}</div><div class="sub">姓名 / 证件 / 手机 / 卡号</div></div>`;

    const customersRows = [
        `<div class="k">去重</div><div class="v">${num(c.duplicates_removed)} 条</div>`,
        `<div class="k">身份证校验失败</div><div class="v">${num(c.invalid?.id_card)}</div>`,
        `<div class="k">手机号非法</div><div class="v">${num(c.invalid?.phone)}</div>`,
        `<div class="k">收入非法</div><div class="v">${num(c.invalid?.income)}</div>`,
        `<div class="k">收入异常值</div><div class="v">${num(c.outliers?.income)}</div>`,
        missingRows(c.missing_before_pct, c.missing_after_pct, ['id_card', 'phone', 'monthly_income', 'birth_date']),
    ].join('');

    const txnRows = [
        `<div class="k">去重</div><div class="v">${num(t.duplicates_removed)} 条</div>`,
        `<div class="k">金额非法/缺失</div><div class="v">${num(t.invalid?.amount)}</div>`,
        `<div class="k">时间无法解析</div><div class="v">${num(t.invalid?.txn_time)}</div>`,
        `<div class="k">卡号非法</div><div class="v">${num(t.invalid?.card_no)}</div>`,
        `<div class="k">未来时间</div><div class="v">${num(t.outliers?.future_time)}</div>`,
        `<div class="k">孤儿客户</div><div class="v">${num(t.referential?.orphan_customer)}</div>`,
        missingRows(t.missing_before_pct, t.missing_after_pct, ['amount', 'txn_time', 'card_no']),
    ].join('');

    const faqRows = [
        `<div class="k">去重/丢弃</div><div class="v">${num(f.duplicates_removed)} 条</div>`,
        `<div class="k">空答案</div><div class="v">${num(f.invalid?.empty_answer)}</div>`,
        missingRows(f.missing_before_pct, f.missing_after_pct, ['question', 'answer']),
    ].join('');

    const docRows = [
        `<div class="k">文档数</div><div class="v">${num(d.docs_out)}</div>`,
        `<div class="k">总字数</div><div class="v">${num(d.total_chars)}</div>`,
        `<div class="k">最短 / 最长</div><div class="v">${num(d.min_chars)} / ${num(d.max_chars)}</div>`,
        `<div class="k">元数据问题</div><div class="v">${num((d.problems || []).length)}</div>`,
    ].join('');

    $('#dq-panel').innerHTML = `
        <div class="panel-head"><h3>分表质量明细</h3><span class="muted">生成时间：${esc(report.generated_at || '')}</span></div>
        <div class="dq-grid">
            ${dqTableBlock('客户表 customers', c, customersRows)}
            ${dqTableBlock('交易表 transactions', t, txnRows)}
            ${dqTableBlock('FAQ 表 faq', f, faqRows)}
            ${dqTableBlock('制度文档 documents', d, docRows)}
        </div>
        <div style="margin-top:16px" class="hint">
            规则：去空白 → 主键去重 → 证件校验 → 手机号/卡号规范化 → 金额与时间解析 → 参照完整性 → PII 脱敏。
            所有规则都在 <code>etl/clean_pipeline.py</code>，可逐条审计。
        </div>`;
}

$('#refresh-data').addEventListener('click', () => {
    $('#dq-panel').dataset.loaded = '';
    loadDataQuality();
    toast('已刷新质量报告');
});

/* ---------------- 评测 ---------------- */
function renderEvalMetrics(report) {
    $('#eval-metrics').innerHTML = `
        <div class="stat-card accent"><div class="label">Recall@5</div><div class="value">${pct(report.recallAtK * 100)}</div><div class="sub">期望文档是否进入前 5</div></div>
        <div class="stat-card"><div class="label">MRR</div><div class="value">${Number(report.mrr).toFixed(3)}</div><div class="sub">首个正确结果的平均倒数排名</div></div>
        <div class="stat-card"><div class="label">答案要点覆盖</div><div class="value">${pct(report.coverage * 100)}</div><div class="sub">关键词是否出现在答案中</div></div>
        <div class="stat-card"><div class="label">平均耗时</div><div class="value">${Math.round(report.avgLatencyMs)}<small style="font-size:12px"> ms</small></div><div class="sub">检索 + 抽取回答</div></div>`;
}

function renderEvalTable(report) {
    const rows = (report.cases || []).map(c => {
        const ok = c.recall > 0;
        const missing = (c.missingKeywords || []).join('、');
        return `<tr>
            <td>${esc(c.id)}</td>
            <td>${esc(c.question)}</td>
            <td>${esc((c.retrievedDocIds || []).slice(0, 3).join(', '))}</td>
            <td><span class="badge ${ok ? 'ok' : 'bad'}">${ok ? '命中' : '未命中'}</span></td>
            <td class="num">${Number(c.mrr).toFixed(2)}</td>
            <td class="num">${pct(c.coverage * 100)}</td>
            <td>${missing ? `<span class="badge warn">${esc(missing)}</span>` : '<span class="badge ok">全覆盖</span>'}</td>
        </tr>`;
    }).join('');
    $('#eval-table').innerHTML = `
        <table>
            <thead><tr><th>ID</th><th>问题</th><th>Top 检索文档</th><th>召回</th><th class="num">MRR</th><th class="num">覆盖</th><th>缺失关键词</th></tr></thead>
            <tbody>${rows || '<tr><td colspan="7" class="empty">暂无数据</td></tr>'}</tbody>
        </table>`;
    $('#eval-time').textContent = report.runId ? `运行 #${report.runId}` : '';
}

async function loadEval() {
    try {
        const runs = await api('/api/eval/runs');
        if (!runs.length) {
            $('#eval-history').innerHTML = '<div class="empty">还没有评测记录。</div>';
            return;
        }
        if (!state.evalLoaded) {
            const detail = await api('/api/eval/runs/' + runs[0].id);
            renderEvalMetrics(detail);
            renderEvalTable(detail);
            state.evalLoaded = true;
        }
        $('#eval-history').innerHTML = `
            <table>
                <thead><tr><th>#</th><th>时间</th><th class="num">样本</th><th class="num">Recall@5</th><th class="num">MRR</th><th class="num">覆盖</th><th class="num">耗时</th><th></th></tr></thead>
                <tbody>${runs.map(r => `<tr>
                    <td>${r.id}</td>
                    <td>${esc((r.runAt || '').replace('T', ' ').slice(0, 19))}</td>
                    <td class="num">${r.caseCount}</td>
                    <td class="num">${pct(r.recallAtK * 100)}</td>
                    <td class="num">${Number(r.mrr).toFixed(3)}</td>
                    <td class="num">${pct(r.coverage * 100)}</td>
                    <td class="num">${Math.round(r.avgLatencyMs)} ms</td>
                    <td><button class="btn ghost" style="padding:4px 9px;font-size:11px" data-run="${r.id}">查看</button></td>
                </tr>`).join('')}</tbody>
            </table>`;
    } catch (e) {
        $('#eval-history').innerHTML = `<div class="empty">读取失败：${esc(e.message)}</div>`;
    }
}

$('#eval-history').addEventListener('click', async e => {
    const btn = e.target.closest('[data-run]');
    if (!btn) return;
    try {
        const detail = await api('/api/eval/runs/' + btn.dataset.run);
        renderEvalMetrics(detail);
        renderEvalTable(detail);
    } catch (err) { toast(err.message, true); }
});

$('#run-eval').addEventListener('click', async () => {
    const btn = $('#run-eval');
    btn.disabled = true;
    btn.textContent = '评测运行中…';
    try {
        const report = await api('/api/eval/run?limit=30&useLlm=false', { method: 'POST' });
        renderEvalMetrics(report);
        renderEvalTable(report);
        state.evalLoaded = true;
        toast(`评测完成：Recall@5 ${pct(report.recallAtK * 100)}，覆盖率 ${pct(report.coverage * 100)}`);
        loadStats();
        await loadEvalHistoryOnly();
    } catch (e) {
        toast('评测失败：' + e.message, true);
    } finally {
        btn.disabled = false;
        btn.textContent = '运行 30 条评测';
    }
});

async function loadEvalHistoryOnly() {
    try {
        const runs = await api('/api/eval/runs');
        if (!runs.length) return;
        $('#eval-history').innerHTML = `
            <table>
                <thead><tr><th>#</th><th>时间</th><th class="num">样本</th><th class="num">Recall@5</th><th class="num">MRR</th><th class="num">覆盖</th><th class="num">耗时</th><th></th></tr></thead>
                <tbody>${runs.map(r => `<tr>
                    <td>${r.id}</td>
                    <td>${esc((r.runAt || '').replace('T', ' ').slice(0, 19))}</td>
                    <td class="num">${r.caseCount}</td>
                    <td class="num">${pct(r.recallAtK * 100)}</td>
                    <td class="num">${Number(r.mrr).toFixed(3)}</td>
                    <td class="num">${pct(r.coverage * 100)}</td>
                    <td class="num">${Math.round(r.avgLatencyMs)} ms</td>
                    <td><button class="btn ghost" style="padding:4px 9px;font-size:11px" data-run="${r.id}">查看</button></td>
                </tr>`).join('')}</tbody>
            </table>`;
    } catch { }
}

/* ---------------- 知识库 ---------------- */
function renderKbStats(stats) {
    if (!stats) return;
    const fb = stats.feedback || {};
    $('#kb-stats').innerHTML = `
        <div class="stat-card"><div class="label">文档</div><div class="value">${num(stats.documents)}</div><div class="sub">MySQL 元数据</div></div>
        <div class="stat-card accent"><div class="label">知识切片</div><div class="value">${num(stats.chunks)}</div><div class="sub">Elasticsearch 索引</div></div>
        <div class="stat-card"><div class="label">问答次数</div><div class="value">${num(stats.chats)}</div><div class="sub">已落库审计</div></div>
        <div class="stat-card"><div class="label">好评率</div><div class="value">${fb.total ? pct(fb.positiveRate) : '--'}</div><div class="sub">${num(fb.up)} 赞 / ${num(fb.down)} 踩</div></div>`;
}

async function loadKb() {
    try {
        const [docs, stats] = await Promise.all([api('/api/kb/documents'), api('/api/admin/stats')]);
        renderKbStats(stats);
        $('#kb-count').textContent = docs.length + ' 篇';
        const rows = docs.map(d => `<tr>
            <td><strong>${esc(d.title)}</strong><div class="muted">${esc(d.id)}</div></td>
            <td>${esc(d.domain || '未分类')}</td>
            <td>${esc(d.securityLevel || '内部')}</td>
            <td class="num">${d.chunkCount}</td>
            <td class="num">${num(d.charCount)}</td>
            <td><span class="badge ${d.status === 'READY' ? 'ok' : d.status === 'FAILED' ? 'bad' : 'warn'}">${esc(d.status)}</span></td>
            <td>${esc((d.updatedAt || '').replace('T', ' ').slice(0, 16))}</td>
        </tr>`).join('');
        $('#kb-table').innerHTML = `
            <table>
                <thead><tr><th>文档</th><th>领域</th><th>密级</th><th class="num">切片</th><th class="num">字数</th><th>状态</th><th>更新时间</th></tr></thead>
                <tbody>${rows || '<tr><td colspan="7" class="empty">暂无文档</td></tr>'}</tbody>
            </table>`;
    } catch (e) {
        $('#kb-table').innerHTML = `<div class="empty">读取失败：${esc(e.message)}</div>`;
    }
}

$('#upload-btn').addEventListener('click', () => $('#file-input').click());
$('#file-input').addEventListener('change', async e => {
    const file = e.target.files[0];
    if (!file) return;
    const form = new FormData();
    form.append('file', file);
    form.append('domain', '客户上传');
    form.append('securityLevel', '内部');
    $('#upload-btn').disabled = true;
    $('#upload-btn').textContent = '上传解析中…';
    try {
        const doc = await api('/api/kb/import', { method: 'POST', body: form });
        toast(`已导入《${doc.title}》，${doc.chunkCount} 个切片`);
        await loadKb();
        await loadStats();
    } catch (err) {
        toast('导入失败：' + err.message, true);
    } finally {
        $('#upload-btn').disabled = false;
        $('#upload-btn').textContent = '上传文档';
        e.target.value = '';
    }
});

$('#reindex-btn').addEventListener('click', async () => {
    const btn = $('#reindex-btn');
    btn.disabled = true;
    btn.textContent = '重建中…';
    try {
        const r = await api('/api/kb/reindex', { method: 'POST' });
        toast(`已重建 ${r.reindexed} 篇文档索引`);
        await loadKb();
    } catch (e) {
        toast('重建失败：' + e.message, true);
    } finally {
        btn.disabled = false;
        btn.textContent = '重建索引';
    }
});

/* ---------------- RTF 数据源 ---------------- */
function renderRtfStats(status, tables) {
    const binlog = status.binlog || {};
    const connected = !!status.connected;
    const kb = tables.find(t => t.name === 'kb_document');
    $('#rtf-stats').innerHTML = `
        <div class="stat-card ${connected ? 'accent' : 'warn'}">
            <div class="label">RTF 源库</div>
            <div class="value">${connected ? '已连接' : '不可用'}</div>
            <div class="sub">${connected ? 'test 库 · rtfuser' : esc(status.error || '')}</div>
        </div>
        <div class="stat-card"><div class="label">源表</div><div class="value">${num(status.tableCount)}</div><div class="sub">test_usermessage / test_studentscore / kb_document</div></div>
        <div class="stat-card"><div class="label">kb_document</div><div class="value">${num(kb ? kb.rows : status.kbDocuments)}</div><div class="sub">知识文档源表</div></div>
        <div class="stat-card ${binlog.running ? 'accent' : ''}">
            <div class="label">binlog 监听</div>
            <div class="value">${binlog.running ? '运行中' : '未启动'}</div>
            <div class="sub">已处理 ${num(binlog.events || 0)} 条事件</div>
        </div>`;
    $('#rtf-source-note').textContent = connected
        ? 'RTF 源库与 rtf-lake 的 binlog.properties 结构对齐；生产改 RTF_DB_URL 即可。'
        : '请确认 rtf-mysql 容器已启动，且 RTF_ENABLED=true。';
}

function renderRtfTables(tables) {
    const rows = tables.map(t => `
        <tr data-rtf-table="${esc(t.name)}" style="cursor:pointer">
            <td><strong>${esc(t.name)}</strong></td>
            <td class="num">${num(t.rows)}</td>
            <td class="muted">${esc((t.columns || []).join(', '))}</td>
            <td><span class="badge info">预览</span></td>
        </tr>`).join('');
    $('#rtf-tables').innerHTML = `
        <table>
            <thead><tr><th>表名</th><th class="num">行数</th><th>字段</th><th></th></tr></thead>
            <tbody>${rows || '<tr><td colspan="4" class="empty">无源表</td></tr>'}</tbody>
        </table>`;
}

async function previewRtf(table) {
    if (!table) return;
    $('#rtf-preview-title').textContent = table;
    $('#rtf-preview').innerHTML = '<div class="empty">读取中…</div>';
    try {
        const data = await api('/api/rtf/preview?table=' + encodeURIComponent(table) + '&limit=20');
        const cols = data.columns || [];
        const rows = (data.rows || []).map(row => `<tr>${cols.map(c => {
            let v = row[c];
            if (v == null) v = '';
            v = String(v).replace(/\s+/g, ' ');
            if (v.length > 120) v = v.slice(0, 120) + '…';
            return `<td>${esc(v)}</td>`;
        }).join('')}</tr>`).join('');
        $('#rtf-preview').innerHTML = `
            <table>
                <thead><tr>${cols.map(c => `<th>${esc(c)}</th>`).join('')}</tr></thead>
                <tbody>${rows || `<tr><td colspan="${cols.length || 1}" class="empty">空表</td></tr>`}</tbody>
            </table>`;
    } catch (e) {
        $('#rtf-preview').innerHTML = `<div class="empty">读取失败：${esc(e.message)}</div>`;
    }
}

function renderRtfEvents(events) {
    const rows = (events || []).map(e => `
        <tr>
            <td>${e.id}</td>
            <td>${esc(e.db)}.${esc(e.tb)}</td>
            <td><span class="badge ${e.opt === 'delete' ? 'bad' : e.opt === 'update' ? 'warn' : 'ok'}">${esc(e.opt)}</span></td>
            <td>${e.applied ? '<span class="badge ok">已应用</span>' : '<span class="badge info">仅记录</span>'}</td>
            <td>${esc(e.message || '')}</td>
            <td>${esc((e.receivedAt || '').replace('T', ' ').slice(0, 19))}</td>
        </tr>`).join('');
    $('#rtf-events').innerHTML = `
        <table>
            <thead><tr><th>#</th><th>表</th><th>操作</th><th>结果</th><th>说明</th><th>时间</th></tr></thead>
            <tbody>${rows || '<tr><td colspan="6" class="empty">暂无事件；改一条 kb_document 或点“模拟 RTF 变更”</td></tr>'}</tbody>
        </table>`;
}

async function loadRtf() {
    try {
        const [status, tables, events] = await Promise.all([
            api('/api/rtf/status'),
            api('/api/rtf/tables'),
            api('/api/rtf/events/recent'),
        ]);
        state.rtfStatus = status;
        renderRtfStats(status, tables);
        renderRtfTables(tables);
        renderRtfEvents(events);
        const preferred = tables.find(t => t.name === 'kb_document') || tables[0];
        if (preferred) previewRtf(preferred.name);
    } catch (e) {
        $('#rtf-stats').innerHTML = '';
        const msg = e.message.includes('404') ? 'RTF 集成未启用（需要设置 RTF_ENABLED=true 并启动 rtf-mysql）' : e.message;
        $('#rtf-tables').innerHTML = `<div class="empty">${esc(msg)}</div>`;
        $('#rtf-preview').innerHTML = '';
        $('#rtf-events').innerHTML = '';
    }
}

$('#rtf-tables').addEventListener('click', e => {
    const tr = e.target.closest('[data-rtf-table]');
    if (tr) previewRtf(tr.dataset.rtfTable);
});

$('#rtf-refresh').addEventListener('click', () => {
    loadRtf();
    toast('已刷新 RTF 源库');
});

$('#rtf-sync').addEventListener('click', async () => {
    const btn = $('#rtf-sync');
    btn.disabled = true;
    btn.textContent = '同步中…';
    try {
        const r = await api('/api/rtf/sync-kb', { method: 'POST' });
        toast(`同步完成：${r.synced} 篇，跳过 ${r.skipped}，失败 ${r.failed}`);
        await loadRtf();
        await loadStats();
    } catch (e) {
        toast('同步失败：' + e.message, true);
    } finally {
        btn.disabled = false;
        btn.textContent = '同步 kb_document';
    }
});

$('#rtf-simulate').addEventListener('click', async () => {
    try {
        const r = await api('/api/rtf/demo-update', { method: 'POST' });
        const running = state.rtfStatus && state.rtfStatus.binlog && state.rtfStatus.binlog.running;
        toast(running
            ? `已修改 RTF 源库 ${r.updated} 行，等待 binlog 同步…`
            : `已修改 RTF 源库 ${r.updated} 行；binlog 监听未启动，请点“同步 kb_document”`);
        await new Promise(resolve => setTimeout(resolve, 2200));
        await loadRtf();
        await loadStats();
    } catch (e) {
        toast('模拟变更失败：' + e.message, true);
    }
});

/* ---------------- 启动 ---------------- */
(async function init() {
    const stats = await loadStats();
    if (stats) renderKbStats(stats);
    loadEval();
    if (location.hash) switchView(location.hash.replace('#', ''));
    setInterval(loadStats, 60000);
})();
