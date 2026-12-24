/**
 * Đếm lượt gọi mỗi phút theo từng cặp (khóa, model). Google tính hạn mức theo project, nên mỗi khóa ở đây
 * phải thuộc một project riêng; `limits` là hạn mức của MỘT khóa.
 */
function createQuota(models, limits, now = Date.now, keys = 1) {
  const buckets = models.flatMap((model) => {
    const rpm = Number(limits[model] ?? 5);
    if (!Number.isSafeInteger(rpm) || rpm < 1) throw Error('RPM không hợp lệ cho ' + model);
    return Array.from({ length: keys }, (_, key) => ({ model, key, rpm, used: [], until: 0 }));
  });
  const lastTurn = Array(keys).fill(0);
  let turn = 0;

  /**
   * Giữ một lượt gọi: ưu tiên model chính trên mọi khóa, hết mới sang model dự phòng.
   * Trong cùng một model thì lấy khóa lâu chưa dùng nhất. `tried`: các bucket đã thử trong yêu cầu này.
   */
  function reserve(tried = new Set()) {
    const time = now();
    let earliest = Infinity;
    let pick = null;
    for (const bucket of buckets) {
      if (pick && pick.model !== bucket.model) break;
      bucket.used = bucket.used.filter((t) => time - t < 60000);
      const ready = Math.max(bucket.until, bucket.used.length >= bucket.rpm ? bucket.used[0] + 60000 : 0);
      earliest = Math.min(earliest, ready);
      if (ready > time || tried.has(bucket)) continue;
      if (!pick || lastTurn[bucket.key] < lastTurn[pick.key]) pick = bucket;
    }
    if (!pick) return { wait: Math.max(1, Math.ceil((earliest - time) / 1000)) };
    pick.used.push(time);
    lastTurn[pick.key] = ++turn;
    return { bucket: pick };
  }

  /** Tạm nghỉ. scope: 'bucket' (một khóa với một model), 'key' (cả khóa) hoặc 'model' (model đó trên mọi khóa). */
  function pause(bucket, seconds, scope = 'bucket') {
    const until = now() + seconds * 1000;
    for (const item of buckets) {
      const hit = scope === 'bucket' ? item === bucket : item[scope] === bucket[scope];
      if (hit) item.until = Math.max(item.until, until);
    }
  }

  /** Hạn mức hiện tại của từng model, cộng dồn mọi khóa, cho Web Admin (chỉ đọc, không đổi bộ đếm). */
  function snapshot() {
    const time = now();
    return models.map((model) => {
      const items = buckets.filter((b) => b.model === model);
      const paused = items.filter((b) => b.until > time);
      return {
        model,
        rpm: items.reduce((sum, b) => sum + b.rpm, 0),
        usedLastMinute: items.reduce((sum, b) => sum + b.used.filter((t) => time - t < 60000).length, 0),
        keysPaused: paused.length,
        // Model chỉ ngừng hẳn khi mọi khóa đều đang nghỉ.
        pausedUntil: paused.length === items.length ? Math.min(...paused.map((b) => b.until)) : null,
      };
    });
  }
  return { reserve, pause, snapshot };
}

function retrySeconds(response, data, fallback = 60) {
  const header = response.headers.get('retry-after');
  const http = Number(header) || (Date.parse(header) - Date.now()) / 1000;
  const delay = data?.error?.details?.find((detail) => detail.retryDelay)?.retryDelay;
  const seconds = Math.max(http || 0, parseFloat(delay) || 0);
  return seconds > 0 ? Math.ceil(seconds) : fallback;
}

module.exports = { createQuota, retrySeconds };
