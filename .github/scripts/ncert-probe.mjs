// Probes NCERT's official chapter PDFs (textbook/pdf/<code><NN>.pdf) for each candidate book
// code and reports how many chapters exist, so Vidya's library only links to real files.
const codes = process.argv.slice(2);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function ok(url) {
  for (let t = 0; t < 3; t++) {
    try {
      const r = await fetch(url, { method: 'HEAD', redirect: 'follow', headers: { 'user-agent': 'Mozilla/5.0 (link check)' } });
      if (r.status === 404) return false;
      if (r.ok) return (r.headers.get('content-type') ?? '').includes('pdf');
    } catch {}
    await sleep(1500);
  }
  return null; // unknown
}
const out = {};
for (const code of codes) {
  let n = 0;
  let unknown = false;
  for (let i = 1; i <= 25; i++) {
    const r = await ok(`https://ncert.nic.in/textbook/pdf/${code}${String(i).padStart(2, '0')}.pdf`);
    if (r === null) { unknown = true; break; }
    if (!r) break;
    n = i;
    await sleep(250);
  }
  const ps = await ok(`https://ncert.nic.in/textbook/pdf/${code}ps.pdf`);
  out[code] = { chapters: n, prelims: ps, unknown };
  console.log(`::notice title=${code}::chapters=${n} prelims=${ps} unknown=${unknown}`);
}
console.log(JSON.stringify(out));
