const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');
const { X509Certificate, createPrivateKey } = require('node:crypto');

const dir = path.resolve(__dirname, '../.tls');
const key = path.join(dir, 'server.key');
const cert = path.join(dir, 'server.pem');
const target = path.resolve(__dirname, '../../app/src/main/res/raw/notecraft_lan.pem');
fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
if (!fs.existsSync(key) && !fs.existsSync(cert)) {
  const gitSSL = 'C:/Program Files/Git/usr/bin/openssl.exe';
  execFileSync(
    fs.existsSync(gitSSL) ? gitSSL : 'openssl',
    [
      'req',
      '-x509',
      '-newkey',
      'rsa:2048',
      '-nodes',
      '-days',
      '365',
      '-sha256',
      '-subj',
      '/CN=notecraft.invalid',
      '-addext',
      'subjectAltName=DNS:notecraft.invalid,DNS:localhost,IP:127.0.0.1',
      '-addext',
      'basicConstraints=critical,CA:FALSE',
      '-addext',
      'extendedKeyUsage=serverAuth',
      '-keyout',
      key,
      '-out',
      cert,
    ],
    { stdio: 'pipe' },
  );
}
const x509 = new X509Certificate(fs.readFileSync(cert));
if (!x509.checkPrivateKey(createPrivateKey(fs.readFileSync(key)))) throw Error('Sai cặp chứng chỉ TLS');
fs.mkdirSync(path.dirname(target), { recursive: true });
fs.copyFileSync(cert, target);
console.log('Đã sao chép chứng chỉ công khai. Build lại app nếu thay chứng chỉ.');
