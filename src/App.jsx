import { useEffect, useState } from 'react';
import { invoke } from '@tauri-apps/api/core';
import { Folder, File, ArrowLeft, RefreshCw, HardDrive, Smartphone, Wifi, AlertCircle } from 'lucide-react';
import './styles.css';

export default function App() {
 const [path,setPath]=useState(''),[items,setItems]=useState([]),[loading,setLoading]=useState(true),[error,setError]=useState('');
 async function browse(nextPath) { setLoading(true); setError(''); try { const r=await invoke('list_directory',{path:nextPath||null}); setPath(r.path); setItems(r.items); } catch(e){setError(String(e));} finally{setLoading(false);} }
 useEffect(()=>{browse(null)},[]);
 function parent(){const sep=path.includes('\\\\')?'\\\\':'\\';const parts=path.split(/[\\\\/]/).filter(Boolean);if(parts.length<=1){browse(null);return;}parts.pop();browse((path.startsWith('\\\\')?sep+sep:'')+parts.join(sep));}
 return <div className="app-shell"><aside className="sidebar"><div className="brand"><span className="brand-mark"><Wifi/></span><b>LinkShare</b></div><p className="nav-label">DEVICES</p><div className="nav-item active"><HardDrive size={18}/> This PC <i className="online-dot"/></div><div className="nav-item disabled"><Smartphone size={18}/> Android <small>Not connected</small></div><div className="sidebar-foot"><b>Direct transfer</b><span>Local network · no cloud</span></div></aside>
 <main className="main"><header><div><span>LINKSHARE /</span> LOCAL FILES</div><button onClick={()=>browse(path)}><RefreshCw size={16}/> Refresh</button></header><section className="content"><div className="heading"><div><small>REAL FILE SYSTEM</small><h1>File manager</h1><p>Browse actual files on this Windows PC. No sample data.</p></div><span className="status"><i/> LOCAL ACCESS</span></div>
 <div className="device-card"><HardDrive/><div><b>This PC</b><span>Windows filesystem</span></div><span className="status">AVAILABLE</span></div>
 <div className="browser"><div className="pathbar"><button onClick={parent} disabled={!path}><ArrowLeft size={16}/></button><code>{path||'Loading user folder…'}</code></div>{error&&<div className="error"><AlertCircle/> {error}</div>}
 {loading?<div className="empty">Reading real directory…</div>:<><div className="list-head"><span>Name</span><span>Type</span><span>Size</span></div>{items.map(x=><button className="file-row" key={x.path} onDoubleClick={()=>x.is_dir&&browse(x.path)} disabled={!x.is_dir}><span>{x.is_dir?<Folder className="folder"/>:<File/>}{x.name}</span><span>{x.is_dir?'Folder':'File'}</span><span>{x.is_dir?'—':x.size}</span></button>)}{!items.length&&<div className="empty">This folder is empty.</div>}</>}</div>
 <div className="notice"><Wifi size={16}/> Android pairing and real transfers are not implemented yet. No fake connected device is shown.</div></section></main></div>;
}