const os = require('node:os');
const https = require('node:https');
const fs = require('node:fs');
const path = require('node:path');
const { firebaseServices } = require('./middleware/access');
const { createApp } = require('./app');
const { createGemini } = require('./gemini');
const { startDiscovery, DISCOVERY_PORT } = require('./discovery');

const PORT = Number(process.env.PORT) || 3000;

/** Liệt kê các địa chỉ IPv4 của laptop để biết điện thoại cần gọi địa chỉ nào. */
function lanAddresses() {
  const result = [];
  for (const [name, list] of Object.entries(os.networkInterfaces())) {
    for (const a of list || []) {
      if (a.family !== 'IPv4' || a.internal) continue;
      let note = '';
      if (a.address.startsWith('192.168.137.')) note = '<- laptop đang phát Mobile Hotspot: điện thoại dùng địa chỉ này';
      else if (/vEthernet|WSL|VirtualBox|VMware|OpenVPN|Tailscale/i.test(name)) note = '(mạng ảo, bỏ qua)';
      result.push({ name, address: a.address, note });
    }
  }
  return result;
}

function configuredFirebase() {
  const config = path.join(__dirname, '../../app/google-services.json');
  const project = process.env.FIREBASE_PROJECT_ID || (fs.existsSync(config) && require(config).project_info.project_id);
  return project ? firebaseServices(project) : {};
}

function createServer() {
  const gemini = createGemini();
  const app = createApp(gemini, configuredFirebase());
  const server = https.createServer({
    key: fs.readFileSync(path.join(__dirname, '../.tls/server.key')),
    cert: fs.readFileSync(path.join(__dirname, '../.tls/server.pem')),
    minVersion: 'TLSv1.2',
  }, app);

  return { app, server, gemini };
}

function main() {
  const { app, server, gemini } = createServer();
  server.on('error', error => {
    console.error(error.code === 'EADDRINUSE' ? 'Cổng đang bận. Hãy đóng máy chủ cũ rồi thử lại.' : error.code);
    process.exitCode = 1;
  });
  server.listen(PORT, '0.0.0.0', async () => {
    startDiscovery(PORT);
    console.log('\n=== NoteCraft server đang chạy ===\n');
    console.log('Điện thoại và laptop phải chung một mạng (hotspot). Địa chỉ để nhập vào app:');
    for (const a of lanAddresses()) {
      console.log(`  https://${a.address}:${PORT}   [${a.name}] ${a.note}`);
    }
    console.log(`\nApp có nút "Tự tìm" (UDP ${DISCOVERY_PORT}) nên thường không cần nhập tay.`);
    console.log(`Thử trên laptop: https://localhost:${PORT}/api/health\n`);

    const status = await app.locals.checkModel();
    console.log(gemini.mock ? 'Chế độ mẫu' : status.ok ? '[OK] Đã truy cập model Gemini' : '[!] Không truy cập được model Gemini');
  });

}

if (require.main === module) main();
module.exports = { createServer, configuredFirebase };
