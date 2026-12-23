import { StrictMode, useState, useEffect, FormEvent } from 'react';
import { createRoot } from 'react-dom/client';
import './style.css';

type Principal = { tenantId: string; name: string; role: string; dailyLimit: number };
type Stats = { requestsToday: number; dailyLimit: number; completed: number; cacheHits: number; averageLatencyMs: number };
type History = { id: string; createdAt: string; status: string; model: string; cacheHit: boolean; latencyMs: number; promptChars: number; responseChars: number };
type Result = { id: string; model: string; output: string; cacheHit: boolean; latencyMs: number };

async function api<T>(key: string, path: string, data?: object): Promise<T> {
  const res = await fetch('/api' + path, {
    method: data ? 'POST' : 'GET',
    headers: { Authorization: 'Bearer ' + key, ...(data ? {'Content-Type':'application/json'} : {}) },
    body: data ? JSON.stringify(data) : undefined
  });
  if (!res.ok) throw new Error(({401:'Invalid API key.',403:'Admin access is required.',429:'Daily request limit reached.',502:'The inference provider is unavailable.'} as Record<number,string>)[res.status] || 'Request failed (' + res.status + ').');
  return res.json() as Promise<T>;
}

function App() {
  const [draftKey, setDraftKey] = useState('');
  const [key, setKey] = useState('');
  const [me,setMe] = useState<Principal|null>(null);
  const [stats,setStats] = useState<Stats|null>(null);
  const [history,setHistory] = useState<History[]>([]);
  const [prompt,setPrompt] = useState('');
  const [result,setResult] = useState<Result|null>(null);
  const [error,setError] = useState('');
  const [busy,setBusy] = useState(false);
  const [authBusy,setAuthBusy] = useState(false);
  const [refreshBusy,setRefreshBusy] = useState(false);

  async function refresh(token: string, principal: Principal) {
    const [s,h] = await Promise.all([api<Stats>(token,'/stats'),
      principal.role==='ADMIN' ? api<History[]>(token,'/history') : Promise.resolve([])]);
    setStats(s); setHistory(h);
  }
  async function login(e: FormEvent) {
    e.preventDefault(); setError(''); setAuthBusy(true);
    try {
      const p = await api<Principal>(draftKey,'/me');
      await refresh(draftKey,p);
      setKey(draftKey); setMe(p); setDraftKey('');
    } catch (err) { setError((err as Error).message); }
    finally { setAuthBusy(false); }
  }
  function logout() {
    setKey(''); setMe(null); setStats(null); setHistory([]); setResult(null); setPrompt(''); setError('');
  }
  async function run(e: FormEvent) {
    e.preventDefault(); if (!me || !prompt.trim()) return;
    setBusy(true); setResult(null); setError('');
    try { setResult(await api<Result>(key,'/infer',{prompt})); }
    catch (err) { setError((err as Error).message); }
    finally {
      try { await refresh(key,me); } catch (err) { setError((err as Error).message); }
      setBusy(false);
    }
  }
  async function manualRefresh() {
    if (!me) return;
    setRefreshBusy(true); setError('');
    try { await refresh(key,me); } catch (err) { setError((err as Error).message); }
    finally { setRefreshBusy(false); }
  }
  useEffect(() => { document.title = me ? me.name + ' | Tenant LLM Console' : 'Tenant LLM Console'; }, [me]);
  const fmt = new Intl.NumberFormat('en-US');
  const daily = stats ? Math.min(100,stats.requestsToday / stats.dailyLimit * 100) : 0;
  if (!me) return <main className="login">
    <div className="brand"><span className="logo">T</span> Tenant LLM</div>
    <section className="panel sign-in">
      <p className="eyebrow">Workspace access</p>
      <h1>Connect your tenant</h1>
      <p className="muted">Enter your API key to access inference and usage analytics.</p>
      <form onSubmit={login}>
        <label htmlFor="key">API key</label>
        <input id="key" type="password" autoComplete="off" value={draftKey} onChange={e=>setDraftKey(e.target.value)} placeholder="Enter tenant key" required />
        <button disabled={authBusy || !draftKey.trim()}>{authBusy?'Connecting…':'Connect workspace'}</button>
      </form>
      {error && <p role="alert" className="error">{error}</p>}
      <p className="footnote">Local demo keys are configured in your .env file. Keys are kept in memory for this session only.</p>
    </section>
  </main>;
  return <main className="shell">
    <aside className="sidebar">
      <div className="brand"><span className="logo">T</span> Tenant LLM</div>
      <div className="workspace"><span className="dot"/><div><strong>{me.name}</strong><small>{me.role.toLowerCase()} access</small></div></div>
      <nav><a href="#overview">Overview</a><a href="#playground">Inference playground</a>{me.role==='ADMIN'&&<a href="#history">Request history</a>}</nav>
      <button className="secondary logout" onClick={logout} disabled={busy || refreshBusy}>Disconnect</button>
    </aside>
    <div className="content">
      <header><div><p className="eyebrow">Workspace / Overview</p><h1 id="overview">Usage overview</h1><p className="muted">Tenant-scoped inference and activity.</p></div><button className="secondary" onClick={manualRefresh} disabled={refreshBusy || busy}>{refreshBusy?'Refreshing…':'Refresh'}</button></header>
      {error && <p role="alert" className="error">{error}</p>}
      <div className="metrics">
        <section className="panel metric"><p>Requests today (UTC)</p><strong>{fmt.format(stats?.requestsToday ?? 0)} <span>/ {stats?.dailyLimit ?? me.dailyLimit}</span></strong><div className="meter"><div style={{width:daily+'%'}}/></div></section>
        <section className="panel metric"><p>Successful requests</p><strong>{fmt.format(stats?.completed ?? 0)}</strong><small>All time</small></section>
        <section className="panel metric"><p>Cache hit rate</p><strong>{stats?.completed ? Math.round(stats.cacheHits/stats.completed*100) : 0}%</strong><small>{stats?.cacheHits ?? 0} cached responses</small></section>
        <section className="panel metric"><p>Average latency</p><strong>{Math.round(stats?.averageLatencyMs ?? 0)} <span>ms</span></strong><small>Successful requests</small></section>
      </div>
      <section className="panel playground" id="playground">
        <h2>Inference playground</h2><p className="muted">Send a prompt to the configured provider. Every accepted request counts toward the daily quota.</p>
        <form onSubmit={run}><label htmlFor="prompt">Prompt</label><textarea id="prompt" rows={5} maxLength={8000} value={prompt} onChange={e=>setPrompt(e.target.value)} placeholder="Summarize the steps in an expense approval workflow…" required/>
          <div className="form-row"><small>{prompt.length.toLocaleString()} / 8,000 characters</small><button disabled={busy||!prompt.trim()}>{busy?'Running…':'Run inference'}</button></div>
        </form>
        {result && <section className="output"><div className="form-row"><h3>Response</h3><small>{result.model} · {result.latencyMs} ms · {result.cacheHit?'Cache hit':'Provider'}</small></div><pre>{result.output}</pre></section>}
      </section>
      {me.role==='ADMIN' && <section className="panel history" id="history"><h2>Request history</h2><p className="muted">The latest 100 requests for this tenant. Prompt and response contents are not stored in history.</p>
        {history.length ? <div className="table-wrap"><table><thead><tr>{['Time (local)','Model','Status','Cache','Latency','Input chars'].map(x=><th key={x}>{x}</th>)}</tr></thead><tbody>{history.map(x=><tr key={x.id}><td>{new Date(x.createdAt).toLocaleString()}</td><td>{x.model}</td><td><span className={'status '+(x.status==='SUCCESS'?'ok':'bad')}>{x.status}</span></td><td>{x.cacheHit?'Hit':'Miss'}</td><td>{x.latencyMs} ms</td><td>{x.promptChars}</td></tr>)}</tbody></table></div>:<p className="empty">No requests yet. Run an inference to populate your history.</p>}
      </section>}
    </div>
  </main>;
}

createRoot(document.getElementById('root')!).render(<StrictMode><App/></StrictMode>);
