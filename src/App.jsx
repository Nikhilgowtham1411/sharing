import { useMemo, useRef, useState } from 'react';
import {
  ArrowDownToLine, ArrowLeft, ArrowLeftRight, ArrowUpFromLine, Check,
  ChevronDown, ChevronRight, CircleHelp, Clock3, CloudUpload, Computer,
  Copy, File, FileArchive, FileImage, FileText, Film, Folder, FolderOpen,
  HardDrive, History, Link2, MoreHorizontal, Pause, Play, Plus, QrCode,
  Search, Settings, Smartphone, Sparkles, Wifi, X, Zap
} from 'lucide-react';

const pcItems = [
  { name: 'Desktop', type: 'folder', date: 'Today' },
  { name: 'Documents', type: 'folder', date: 'Yesterday' },
  { name: 'Downloads', type: 'folder', date: 'Today' },
  { name: 'Music', type: 'folder', date: 'Dec 20' },
  { name: 'Pictures', type: 'folder', date: 'Dec 25' },
  { name: 'Videos', type: 'folder', date: 'Dec 26' },
  { name: 'Movie.mkv', type: 'video', size: '4.20 GB', date: 'Dec 27' },
  { name: 'IMG_4829.jpg', type: 'image', size: '8.7 MB', date: 'Dec 27' },
  { name: 'Notes.pdf', type: 'pdf', size: '2.1 MB', date: 'Dec 26' }
];
const phoneItems = [
  { name: 'Android', type: 'folder', date: 'Dec 10' },
  { name: 'DCIM', type: 'folder', date: 'Dec 27' },
  { name: 'Download', type: 'folder', date: 'Today' },
  { name: 'Movies', type: 'folder', date: 'Dec 24' },
  { name: 'Music', type: 'folder', date: 'Dec 20' },
  { name: 'Pictures', type: 'folder', date: 'Dec 25' },
  { name: 'WhatsApp', type: 'folder', date: 'Dec 21' },
  { name: 'VID_20261227.mp4', type: 'video', size: '1.3 GB', date: 'Dec 27' },
  { name: 'IMG_20261227.jpg', type: 'image', size: '5.1 MB', date: 'Dec 27' }
];

function FileGlyph({ type }) {
  if (type === 'folder') return <Folder className="folder-glyph" size={19} fill="currentColor" />;
  if (type === 'video') return <Film className="video-glyph" size={18} />;
  if (type === 'image') return <FileImage className="image-glyph" size={18} />;
  if (type === 'pdf') return <FileText className="pdf-glyph" size={18} />;
  return <File size={18} />;
}

function FilePane({ title, subtitle, storage, path, items, selected, onSelect, onDrop, side }) {
  const [query, setQuery] = useState('');
  const filtered = useMemo(() => items.filter(item => item.name.toLowerCase().includes(query.toLowerCase())), [items, query]);
  return <section className="file-pane" onDragOver={e => e.preventDefault()} onDrop={onDrop}>
    <div className="pane-device">
      <div className="device-icon">{side === 'pc' ? <Computer /> : <Smartphone />}</div>
      <div className="device-meta"><strong>{title}</strong><span>{subtitle}</span></div>
      <div className="storage"><span>{storage}</span><div className="storage-track"><i style={{width: side === 'pc' ? '33%' : '62%'}} /></div></div>
    </div>
    <div className="pathbar"><ArrowLeft size={16}/><span className="path">{path}</span><label className="searchbox"><Search size={15}/><input value={query} onChange={e => setQuery(e.target.value)} placeholder="Search files"/></label><MoreHorizontal size={19}/></div>
    <div className="file-head"><span>Name</span><span>Size</span><span>Modified</span></div>
    <div className="file-list">
      {filtered.map(item => <div key={item.name} draggable onDragStart={e => e.dataTransfer.setData('text/plain', JSON.stringify({name:item.name,side}))} onClick={() => onSelect(item.name)} className={'file-row ' + (selected === item.name ? 'selected' : '')}>
        <span className="file-name"><FileGlyph type={item.type}/>{item.name}</span><span>{item.size || '—'}</span><span>{item.date}</span>
      </div>)}
      {!filtered.length && <div className="empty-search">No matching files</div>}
    </div>
    <div className="pane-footer"><span>{filtered.length} items</span><span><HardDrive size={13}/> Local device</span></div>
  </section>;
}

export default function App() {
  const [active, setActive] = useState('Files');
  const [selectedPc, setSelectedPc] = useState('Movie.mkv');
  const [selectedPhone, setSelectedPhone] = useState('');
  const [connected, setConnected] = useState(true);
  const [pairOpen, setPairOpen] = useState(false);
  const [code, setCode] = useState('');
  const [transfers, setTransfers] = useState([
    {name:'Movie.mkv', detail:'Sending to Realme 6', progress:68, speed:'—', size:'2.86 GB / 4.20 GB', status:'active'}
  ]);
  const [notice, setNotice] = useState('Ready to transfer');
  const [speedMode, setSpeedMode] = useState(true);
  const fileInput = useRef(null);

  const queue = (name, destination) => {
    setTransfers(old => [...old, {name, detail:'Queued for ' + destination, progress:0, speed:'Waiting', size:'Waiting', status:'queued'}]);
    setNotice(name + ' added to transfer queue');
  };
  const dropToPhone = e => {
    e.preventDefault();
    try { const item = JSON.parse(e.dataTransfer.getData('text/plain')); if(item.side === 'pc') queue(item.name, 'Realme 6'); } catch {}
  };
  const dropToPc = e => {
    e.preventDefault();
    try { const item = JSON.parse(e.dataTransfer.getData('text/plain')); if(item.side === 'phone') queue(item.name, 'This PC'); } catch {}
  };
  const addLocalFiles = e => {
    [...(e.target.files || [])].forEach(file => queue(file.name, 'Realme 6'));
    e.target.value = '';
  };

  return <div className="app-shell">
    <aside className="sidebar">
      <div className="brand"><span className="brand-mark"><Link2 size={25}/></span><span>LinkShare</span><small>EARLY ACCESS</small></div>
      <div className="nav-label">WORKSPACE</div>
      {[[FolderOpen,'Files'],[ArrowUpFromLine,'Send'],[ArrowDownToLine,'Receive'],[Smartphone,'Devices'],[History,'History']].map(([Icon,label]) =>
        <button key={label} className={'nav-item '+(active===label?'active':'')} onClick={()=>setActive(label)}><Icon size={18}/>{label}{label==='Devices' && connected && <i className="online-dot"/>}</button>)}
      <div className="sidebar-bottom"><button className="nav-item" onClick={()=>setActive('Settings')}><Settings size={18}/>Settings</button><div className="speed-card"><div><Zap size={17} fill="currentColor"/> <b>Direct transfer</b></div><p>Local network · P2P ready</p><span><i/> No cloud upload</span></div><div className="profile"><div className="avatar">N</div><div><b>This PC</b><span>Windows device</span></div><MoreHorizontal size={18}/></div></div>
    </aside>

    <main className="main">
      <header className="topbar"><div className="mobile-brand"><Link2/> LinkShare</div><div className="breadcrumbs">Workspace <ChevronRight size={14}/><b>{active}</b></div><div className="top-actions"><button className="icon-btn" title="Help"><CircleHelp size={18}/></button><button className="icon-btn" title="Settings" onClick={()=>setActive('Settings')}><Settings size={18}/></button><button className="connect-pill" onClick={()=>setPairOpen(true)}><i className={connected?'online-dot':''}/>{connected?'Realme 6 connected':'Connect device'}<ChevronDown size={15}/></button></div></header>

      <div className="content">
        <div className="page-heading"><div><div className="eyebrow">YOUR DEVICES, ONE WORKSPACE</div><h1>{active === 'Files' ? 'File manager' : active}</h1><p>Move files between devices, directly and wirelessly.</p></div><div className="heading-actions"><button className="secondary-btn" onClick={()=>setPairOpen(true)}><QrCode size={17}/> Pair device</button><button className="primary-btn" onClick={()=>fileInput.current?.click()}><Plus size={17}/> Add files</button><input ref={fileInput} type="file" multiple hidden onChange={addLocalFiles}/></div></div>

        <div className="connection-banner"><div className="connection-symbol"><Wifi size={19}/></div><div><b>{connected?'Two devices connected':'No device connected'}</b><span>{connected?'This PC ↔ Realme 6 · Direct local connection':'Pair a device to start wireless transfers'}</span></div><div className="connection-right"><span className="secure"><i/> {connected?'SECURE SESSION':'NOT CONNECTED'}</span><button onClick={()=>setPairOpen(true)}>{connected?'Manage':'Connect'} <ChevronRight size={15}/></button></div></div>

        <div className="section-title"><div><h2>Browse devices</h2><span>Drag files from one panel and drop them into the other</span></div><button className="subtle-btn" onClick={()=>setNotice('Device list refreshed')}>Refresh <ArrowLeftRight size={15}/></button></div>
        <div className="dual-pane">
          <FilePane title="This PC" subtitle="Windows · Local device" storage="342 GB free of 512 GB" path="C: / Users / Nikhil" items={pcItems} selected={selectedPc} onSelect={setSelectedPc} onDrop={dropToPc} side="pc"/>
          <div className="transfer-bridge"><div><ArrowLeftRight size={18}/></div><span>DRAG & DROP</span></div>
          <FilePane title="Realme 6" subtitle="Android · Connected" storage="48.6 GB free of 128 GB" path="Internal Storage" items={phoneItems} selected={selectedPhone} onSelect={setSelectedPhone} onDrop={dropToPhone} side="phone"/>
        </div>

        <div className="transfer-section"><div className="section-title transfer-title"><div><h2>Transfer queue <span className="count">{transfers.length}</span></h2><span>{notice}</span></div><button className="subtle-btn" onClick={()=>setTransfers([])}>Clear completed</button></div>
          {transfers.length ? transfers.map((t,i)=><div className="transfer-row" key={i}><div className="transfer-file-icon"><Film size={19}/></div><div className="transfer-info"><b>{t.name}</b><span>{t.detail}</span><div className="progress-track"><i style={{width:t.progress+'%'}}/></div></div><div className="transfer-stats"><b>{t.speed}</b><span>{t.size}</span></div><button className="round-action" onClick={()=>setNotice(t.status==='active'?'Transfer paused':'Transfer controls')}><Pause size={16}/></button><button className="round-action" onClick={()=>setTransfers(old=>old.filter((_,n)=>n!==i))}><X size={16}/></button></div>) : <div className="empty-queue"><CloudUpload size={22}/><span>Your transfers will appear here</span></div>}
        </div>
        <div className="footer-note"><Sparkles size={14}/> Built for direct, high-speed device-to-device transfers <span>·</span> <button onClick={()=>setSpeedMode(!speedMode)}>{speedMode?'Performance mode on':'Performance mode off'}</button></div>
      </div>
    </main>

    {pairOpen && <div className="modal-backdrop" onMouseDown={e=>{if(e.target===e.currentTarget)setPairOpen(false)}}><div className="pair-modal"><button className="modal-close" onClick={()=>setPairOpen(false)}><X size={18}/></button><div className="modal-icon"><QrCode size={25}/></div><div className="eyebrow">DEVICE PAIRING</div><h2>Connect a device</h2><p>Scan this QR code from LinkShare on your phone, or enter the pairing code manually.</p><div className="qr-placeholder"><QrCode size={100}/><span>QR preview</span></div><div className="pair-code"><b>482 916</b><button onClick={()=>{navigator.clipboard?.writeText('482916');setNotice('Pairing code copied')}}><Copy size={15}/> Copy</button></div><label className="code-label">Enter a code from another device</label><div className="code-entry"><input value={code} onChange={e=>setCode(e.target.value)} placeholder="6-digit code" maxLength={6}/><button disabled={code.length!==6} onClick={()=>{setNotice('Pairing request prepared');setPairOpen(false)}}>Connect</button></div><small className="modal-foot">Pairing UI preview · secure pairing service is not connected yet.</small></div></div>}
  </div>;
}