const dgram = require('node:dgram');

const DISCOVERY_PORT = 41234;
const MAGIC = 'NOTECRAFT_DISCOVER';

/**
 * Cho app tự tìm máy chủ trong cùng mạng hotspot/Wi-Fi:
 * app gửi gói UDP broadcast "NOTECRAFT_DISCOVER", máy chủ trả lời {name, port}.
 * App lấy địa chỉ IP người gửi + port để ghép thành https://IP:port.
 */
function startDiscovery(httpPort, port = DISCOVERY_PORT) {
  const socket = dgram.createSocket({ type: 'udp4', reuseAddr: true });

  socket.on('message', (msg, rinfo) => {
    if (msg.toString().trim() !== MAGIC) return;
    const reply = Buffer.from(JSON.stringify({ name: 'NoteCraft', port: httpPort }));
    socket.send(reply, rinfo.port, rinfo.address);
    console.log(`Điện thoại ${rinfo.address} đang tìm máy chủ: đã trả lời`);
  });

  socket.on('error', (e) => {
    console.warn(`Không bật được tự tìm máy chủ (UDP ${port}): ${e.message}. Vẫn nhập địa chỉ tay được.`);
    socket.close();
  });

  socket.bind(port, '0.0.0.0');
  return socket;
}

module.exports = { startDiscovery, DISCOVERY_PORT, MAGIC };
