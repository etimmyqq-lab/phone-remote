// Key-checking gateway in front of ws-scrcpy (which has no login of its own and listens only on 127.0.0.1:8011).
// Another phone opens http://LAPTOP-IP:8010/?k=KEY once; the key becomes a cookie, then everything
// (page + WebSocket video/touch) is piped through untouched. Wrong or missing key: 403.
// ponytail: checks the first request of each connection only; later keep-alive requests ride the same authenticated socket
const net = require('net');
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');

const LAN_PORT = 8010;
const UPSTREAM = { host: '127.0.0.1', port: 8011 };
const BIND = process.env.GATEWAY_BIND || '0.0.0.0';
const keyFile = path.join(__dirname, 'web-key.txt');
if (!fs.existsSync(keyFile)) fs.writeFileSync(keyFile, crypto.randomBytes(6).toString('hex'));
const KEY = fs.readFileSync(keyFile, 'utf8').trim();

function same(a, b) {
    const x = Buffer.from(String(a)), y = Buffer.from(b);
    return x.length === y.length && crypto.timingSafeEqual(x, y);
}

// decide from the request head: 'pass' | 'login' | 'deny'
function check(head) {
    const [requestLine, ...headers] = head.split('\r\n');
    const target = requestLine.split(' ')[1] || '';
    const cookie = headers.find((h) => /^cookie:/i.test(h)) || '';
    const c = /(?:^|[;\s])wsk=([0-9a-f]+)/.exec(cookie.slice(7));
    if (c && same(c[1], KEY)) return 'pass';
    const q = /[?&]k=([0-9a-f]+)/.exec(target);
    if (q && same(q[1], KEY)) return 'login';
    return 'deny';
}

function send(sock, status, extra, body) {
    sock.end(`HTTP/1.1 ${status}\r\n${extra}Content-Type: text/plain; charset=utf-8\r\n`
        + `Content-Length: ${Buffer.byteLength(body)}\r\nConnection: close\r\n\r\n${body}`);
}

const server = net.createServer((client) => {
    let buf = Buffer.alloc(0);
    client.setTimeout(10000, () => client.destroy());
    client.on('error', () => {});
    client.on('data', function onData(chunk) {
        buf = Buffer.concat([buf, chunk]);
        const end = buf.indexOf('\r\n\r\n');
        if (end < 0) { if (buf.length > 16384) client.destroy(); return; }
        client.removeListener('data', onData);
        const verdict = check(buf.slice(0, end).toString('latin1'));
        if (verdict === 'login') {
            return send(client, '302 Found',
                `Set-Cookie: wsk=${KEY}; Path=/; HttpOnly; SameSite=Strict; Max-Age=31536000\r\nLocation: /\r\n`, '');
        }
        if (verdict === 'deny') return send(client, '403 Forbidden', '', 'Open the full link shown in the web-remote window');
        client.setTimeout(0);
        const up = net.connect(UPSTREAM, () => { up.write(buf); client.pipe(up).pipe(client); });
        up.on('error', () => send(client, '502 Bad Gateway', '', 'The remote is still starting; wait a few seconds and reload'));
    });
});

if (process.argv[2] === '--selftest') {
    const k = KEY;
    console.assert(check(`GET /?k=${k} HTTP/1.1\r\nHost: x`) === 'login', 'key in url');
    console.assert(check(`GET / HTTP/1.1\r\nCookie: a=1; wsk=${k}`) === 'pass', 'cookie');
    console.assert(check('GET /?k=000 HTTP/1.1\r\nHost: x') === 'deny', 'wrong key');
    console.assert(check('GET / HTTP/1.1\r\nCookie: xwsk=' + k) === 'deny', 'cookie name must match');
    console.log('selftest done');
} else {
    // run ws-scrcpy in this same console: closing the window stops both
    const { spawn } = require('child_process');
    const adbDir = path.join(__dirname, 'scrcpy-win64-v5.0.1');
    spawn(process.execPath, ['index.js'], {
        cwd: path.join(__dirname, 'ws-scrcpy', 'dist'),
        stdio: ['ignore', 'ignore', 'inherit'],
        env: { ...process.env, WS_SCRCPY_CONFIG: path.join(__dirname, 'ws-scrcpy.yaml'),
            PATH: adbDir + path.delimiter + process.env.PATH },
    }).on('exit', (code) => { console.log('ws-scrcpy exited (' + code + ')'); process.exit(1); });
    server.listen(LAN_PORT, BIND, () => {
        const ips = Object.values(os.networkInterfaces()).flat()
            .filter((a) => a.family === 'IPv4' && !a.internal && a.address.startsWith('192.168.'))
            .map((a) => a.address);
        console.log('Open this on the other phone (same Wi-Fi):');
        for (const ip of ips) console.log(`  http://${ip}:${LAN_PORT}/?k=${KEY}`);
        console.log('Keep this window open; closing it stops the remote.');
    });
}
