'use client';

import { useEffect, useRef, useState } from 'react';
import { apiRequest } from '@/lib/api';

type Source = { sourceId: string; businessType: string; businessId: number };
type Answer = { answer: string; citations: Source[]; coverage: { tool: string; scope: string; truncated: boolean; fetchedAt: string }[]; warnings: string[] };
type Message = { role: string; text: string; result?: Answer };
type Session = { id: string; createdAt: string; messages?: Message[] };
const samples = ['我当前有哪些待处理事项？', '查我的待验收工单，再看第一张的处理经过', '今天还有哪些巡检任务没完成？'];

export default function AssistantPage() {
  const [sessions, setSessions] = useState<Session[]>([]);
  const [current, setCurrent] = useState<Session | null>(null);
  const [messages, setMessages] = useState<Message[]>([]);
  const [question, setQuestion] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const running = useRef(false);
  const bottom = useRef<HTMLDivElement>(null);

  useEffect(() => {
    apiRequest<Session[]>('/ai/conversations').then(setSessions).catch(e => setError(e.message));
  }, []);
  useEffect(() => { bottom.current?.scrollIntoView({ behavior: 'smooth' }); }, [messages, busy]);

  async function open(session: Session) {
    if (running.current) return;
    running.current = true; setBusy(true); setError(''); setMessages([]); setCurrent(null);
    try {
      const detail = await apiRequest<Session>(`/ai/conversations/${session.id}`);
      setCurrent(detail); setMessages(detail.messages || []);
    } catch (e) { setError((e as Error).message); }
    finally { running.current = false; setBusy(false); }
  }
  async function send() {
    const text = question.trim();
    if (!text || running.current) return;
    running.current = true; setBusy(true); setError('');
    try {
      let session = current;
      if (!session) {
        session = await apiRequest<Session>('/ai/conversations', { method: 'POST' });
        setCurrent(session); setSessions(s => [session!, ...s]);
      }
      const answer = await apiRequest<Answer>(`/ai/conversations/${session.id}/messages`, {
        method: 'POST', body: JSON.stringify({ message: text }), signal: AbortSignal.timeout(55000),
      });
      setMessages(old => [...old, { role: 'user', text }, { role: 'assistant', text: answer.answer, result: answer }]);
      setQuestion('');
    } catch (e) { setError((e as Error).message); }
    finally { running.current = false; setBusy(false); }
  }
  async function remove(session: Session) {
    if (running.current || !window.confirm('删除此会话及其历史记录？')) return;
    running.current = true; setBusy(true); setError('');
    try {
      await apiRequest(`/ai/conversations/${session.id}`, { method: 'DELETE' });
      setSessions(old => old.filter(s => s.id !== session.id));
      if (current?.id === session.id) { setCurrent(null); setMessages([]); }
    } catch (e) { setError((e as Error).message); }
    finally { running.current = false; setBusy(false); }
  }
  return <>
    <section className="module-header"><div><p>智能运维</p><h1>AI 业务助手</h1><span>查询真实工单、故障与巡检任务，依据记录整理处理经过。</span></div>
      <button className="button secondary" disabled={busy} onClick={() => { setCurrent(null); setMessages([]); setError(''); }}>新建会话</button></section>
    <div className="ai-layout">
      <aside className="ai-sessions"><h2>最近会话</h2>{sessions.length === 0 && <p>提问后自动创建会话</p>}
        {sessions.map((s, index) => <div className="ai-session" key={s.id}>
          <button disabled={busy} aria-pressed={current?.id === s.id} onClick={() => void open(s)}>会话 {sessions.length-index}<small>{new Date(s.createdAt).toLocaleString('zh-CN')}</small></button>
          <button disabled={busy} aria-label="删除会话" onClick={() => void remove(s)}>删除</button>
        </div>)}<p>会话保留 24 小时。可查询范围由你的当前权限决定。</p>
      </aside>
      <section className="ai-chat" aria-label="助手对话">
        <div className="ai-messages" aria-live="polite">
          {!messages.length && <div className="ai-empty"><h2>从一个业务问题开始</h2><p>助手可连续查询记录，并展示本轮使用的业务来源。</p>{samples.map(text => <button className="button secondary" disabled={busy} key={text} onClick={() => setQuestion(text)}>{text}</button>)}</div>}
          {messages.map((m, index) => <article key={index} className={`ai-message ${m.role}`}><strong>{m.role === 'user' ? '你' : '智巡助手'}</strong><p>{m.text}</p>
            {!!m.result?.citations?.length && <details><summary>业务来源（{m.result.citations.length}）</summary>{m.result.citations.map(s => <span className="ai-source" key={s.sourceId}>{({ workOrder: '工单', faultRecord: '故障', inspectionTask: '巡检任务' } as Record<string,string>)[s.businessType]} #{s.businessId}</span>)}</details>}
            {!!m.result?.coverage?.length && <details><summary>查询范围与时间</summary>{m.result.coverage.map((c,i) => <p key={i}>{c.tool} · {c.scope === 'GLOBAL' ? '全局范围' : '本人权限范围'} · {c.fetchedAt}{c.truncated ? ' · 结果未全部展示' : ''}</p>)}</details>}
          </article>)}
          {busy && <p role="status">正在处理，请稍候…</p>}<div ref={bottom} />
        </div>
        {error && <p className="ai-error" role="alert">{error}。请确认服务可用后重试；权限变化时请新建会话。</p>}
        <form className="ai-composer" onSubmit={e => { e.preventDefault(); void send(); }}>
          <label htmlFor="ai-question">你的问题</label><textarea id="ai-question" placeholder="例如：展开第一张工单，整理维修和验收过程" value={question} maxLength={2000} disabled={busy} onChange={e => setQuestion(e.target.value)} rows={3} />
          <div><small>只读查询 · 不执行派单、修改或验收</small><button className="button primary" type="submit" disabled={busy || !question.trim()}>{busy ? '处理中…' : '发送问题'}</button></div>
        </form>
      </section>
    </div>
  </>;
}
