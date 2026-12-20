/** Danh sách agent con định nghĩa sẵn. Không cho tạo agent tại chỗ: agent chỉ có đúng công cụ đã khai báo. */
const AGENTS = Object.fromEntries(
  [
    require('./definitions/hoc-tap'),
    require('./definitions/kiem-tra'),
    require('./definitions/thu-ky'),
    require('./definitions/tong-hop-buoi'),
    require('./definitions/dieu-phoi'),
  ].map((def) => [def.id, def]),
);

/** Ngân sách lượt gọi model theo lối vào (docs/thiet-ke-subagent.md, mục 5). Agent có thể đặt def.budget riêng. */
const BUDGETS = { direct: 4, open: 10 };

module.exports = { AGENTS, BUDGETS };
