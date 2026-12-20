/**
 * Chặn dò mật khẩu Web Admin: đếm số lần sai theo email (và theo IP) trong một cửa sổ thời gian.
 * Sai quá maxFailures thì khóa tạm đến hết cửa sổ, đăng nhập đúng thì xóa bộ đếm.
 *
 * TODO(infra): bộ đếm nằm trong bộ nhớ tiến trình. Chạy nhiều bản server thì chuyển sang Redis
 * (hoặc bảng PostgreSQL) để các bản dùng chung, nếu không kẻ dò có thể chia lượt ra nhiều bản.
 */
function createLoginThrottle({
  maxFailures = 5,
  windowMs = 15 * 60_000,
  maxEntries = 50_000,
  now = Date.now,
} = {}) {
  const failures = new Map();

  function entry(key) {
    const hit = failures.get(key);
    if (hit && now() - hit.first < windowMs) return hit;
    failures.delete(key);
    return null;
  }

  /** Số giây còn bị chặn (0 = được thử). */
  function blockedFor(...keys) {
    let seconds = 0;
    for (const key of keys) {
      const hit = entry(key);
      if (hit && hit.count >= maxFailures) {
        seconds = Math.max(seconds, Math.ceil((hit.first + windowMs - now()) / 1000));
      }
    }
    return seconds;
  }

  function fail(...keys) {
    for (const key of keys) {
      const hit = entry(key);
      if (hit) hit.count += 1;
      else {
        if (failures.size >= maxEntries) failures.delete(failures.keys().next().value);
        failures.set(key, { count: 1, first: now() });
      }
    }
  }

  const reset = (...keys) => keys.forEach((key) => failures.delete(key));

  return { blockedFor, fail, reset };
}

module.exports = { createLoginThrottle };
