/**
 * Diff theo dòng (định dạng unified diff) để Agent đề xuất sửa ghi chú mà người dùng xem trước được.
 * Cắt phần đầu/cuối giống nhau rồi chạy LCS trên phần giữa; phần giữa quá lớn thì coi như thay cả khối.
 */
const MAX_CELLS = 4_000_000;

function lcsOps(a, b) {
  const n = a.length;
  const m = b.length;
  const width = m + 1;
  const dp = new Uint32Array((n + 1) * width);
  for (let i = n - 1; i >= 0; i--) {
    for (let j = m - 1; j >= 0; j--) {
      dp[i * width + j] =
        a[i] === b[j]
          ? dp[(i + 1) * width + j + 1] + 1
          : Math.max(dp[(i + 1) * width + j], dp[i * width + j + 1]);
    }
  }
  const ops = [];
  let i = 0;
  let j = 0;
  while (i < n && j < m) {
    if (a[i] === b[j]) {
      ops.push([' ', a[i++]]);
      j++;
    } else if (dp[(i + 1) * width + j] >= dp[i * width + j + 1]) {
      ops.push(['-', a[i++]]);
    } else {
      ops.push(['+', b[j++]]);
    }
  }
  while (i < n) ops.push(['-', a[i++]]);
  while (j < m) ops.push(['+', b[j++]]);
  return ops;
}

/** Trả về danh sách [op, dòng] với op là ' ' (giữ), '-' (bỏ), '+' (thêm). */
function lineDiff(before, after) {
  const a = before.split('\n');
  const b = after.split('\n');
  let start = 0;
  while (start < a.length && start < b.length && a[start] === b[start]) start++;
  let endA = a.length;
  let endB = b.length;
  while (endA > start && endB > start && a[endA - 1] === b[endB - 1]) {
    endA--;
    endB--;
  }
  const midA = a.slice(start, endA);
  const midB = b.slice(start, endB);
  const middle =
    midA.length * midB.length > MAX_CELLS
      ? [...midA.map((line) => ['-', line]), ...midB.map((line) => ['+', line])]
      : lcsOps(midA, midB);
  return [
    ...a.slice(0, start).map((line) => [' ', line]),
    ...middle,
    ...a.slice(endA).map((line) => [' ', line]),
  ];
}

/**
 * @returns {{ diff: string, added: number, removed: number }} diff rỗng nếu hai bản giống nhau.
 */
function unifiedDiff(before, after, { context = 3, from = 'a/ghi-chu.md', to = 'b/ghi-chu.md' } = {}) {
  const ops = lineDiff(before, after);
  let a = 1;
  let b = 1;
  const rows = ops.map(([op, line]) => {
    const row = { op, line, a, b };
    if (op !== '+') a++;
    if (op !== '-') b++;
    return row;
  });
  const changes = rows.flatMap((row, index) => (row.op === ' ' ? [] : [index]));
  const added = rows.filter((row) => row.op === '+').length;
  const removed = rows.filter((row) => row.op === '-').length;
  if (!changes.length) return { diff: '', added, removed };

  const hunks = [];
  for (const index of changes) {
    const start = Math.max(0, index - context);
    const end = Math.min(rows.length - 1, index + context);
    const last = hunks[hunks.length - 1];
    if (last && start <= last[1] + 1) last[1] = Math.max(last[1], end);
    else hunks.push([start, end]);
  }

  const out = [`--- ${from}`, `+++ ${to}`];
  for (const [start, end] of hunks) {
    const slice = rows.slice(start, end + 1);
    const oldLines = slice.filter((row) => row.op !== '+');
    const newLines = slice.filter((row) => row.op !== '-');
    const oldStart = oldLines.length ? oldLines[0].a : rows[start].a - 1;
    const newStart = newLines.length ? newLines[0].b : rows[start].b - 1;
    out.push(`@@ -${oldStart},${oldLines.length} +${newStart},${newLines.length} @@`);
    for (const row of slice) out.push(row.op + row.line);
  }
  return { diff: out.join('\n'), added, removed };
}

module.exports = { lineDiff, unifiedDiff };
