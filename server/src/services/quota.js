// Một nhóm key của cùng dự án. Đổi key không đặt lại bộ đếm RPM.
function createQuota(models, limits, now = Date.now) {
  const buckets = models.map((model) => {
    const rpm = Number(limits[model] ?? 5);
    if (!Number.isSafeInteger(rpm) || rpm < 1) throw Error('RPM không hợp lệ cho ' + model);
    return { model, rpm, used: [], until: 0 };
  });

  function reserve(exclude) {
    const time = now();
    let earliest = Infinity;
    for (const bucket of buckets) {
      bucket.used = bucket.used.filter((t) => time - t < 60000);
      const ready = Math.max(bucket.until, bucket.used.length >= bucket.rpm ? bucket.used[0] + 60000 : 0);
      earliest = Math.min(earliest, ready);
      if (ready <= time && bucket.model !== exclude) {
        bucket.used.push(time);
        return { bucket };
      }
    }
    return { wait: Math.max(1, Math.ceil((earliest - time) / 1000)) };
  }

  function pause(bucket, seconds, projectWide = false) {
    const until = now() + seconds * 1000;
    for (const item of projectWide ? buckets : [bucket]) item.until = Math.max(item.until, until);
  }

  /** Trạng thái hạn mức hiện tại cho Web Admin (chỉ đọc, không thay đổi bộ đếm). */
  function snapshot() {
    const time = now();
    return buckets.map((bucket) => ({
      model: bucket.model,
      rpm: bucket.rpm,
      usedLastMinute: bucket.used.filter((t) => time - t < 60000).length,
      pausedUntil: bucket.until > time ? bucket.until : null,
    }));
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
