const { z } = require('zod');

/**
 * Khuôn kết quả cho agent. Model đôi khi viết dài hơn hoặc nhiều mục hơn giới hạn: cắt bớt chứ không
 * bỏ cả kết quả, vì một câu hỏi thừa không đáng để người dùng mất toàn bộ phần đã làm.
 */
const text = (max) => z.string().transform((s) => (s.length > max ? s.slice(0, max - 1) + '…' : s));
const list = (item, max) => z.array(item).transform((items) => items.slice(0, max));

/** Bỏ dấu và viết thường, để so từ ngữ dù người dùng gõ có dấu hay không. */
const plain = (s) =>
  String(s ?? '')
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .replace(/đ/gi, 'd')
    .trim()
    .toLowerCase();

/** Giọng viết chung cho mọi câu chữ người dùng đọc thẳng (answer, summary). */
const VOICE = `Cách viết cho người dùng đọc:
- Vào thẳng ý chính ngay câu đầu, câu ngắn, giọng tự nhiên như người quen đang trả lời. Gọi người dùng là "bạn", cần tự xưng thì xưng "mình".
- KHÔNG kể lại quá trình ("Tôi đã kiểm tra các ghi chú…", "Hệ thống ghi nhận…", "Ứng dụng đã biên soạn thành công…"), không mở đầu chung chung ("có một số điểm cần lưu ý"), không khen, không kết bằng lời nhắc chung chung ("để đảm bảo tiến độ").`;

/**
 * Thu hẹp agent con về đúng phần người dùng cần ([wants] là các khóa trong def.wants): bỏ công cụ của phần
 * không cần và cắt các trường kết quả tương ứng. Làm bằng code, vì chỉ dặn trong prompt thì model vẫn hay làm thêm.
 */
function narrow(def, wants) {
  const entries = Object.entries(def.wants ?? {});
  const chosen = entries.filter(([key]) => wants.includes(key)).map(([, part]) => part);
  const skipped = entries.filter(([key]) => !wants.includes(key)).map(([, part]) => part);
  const kept = new Set(chosen.flatMap((part) => part.fields ?? []));
  const dropFields = [...new Set(skipped.flatMap((part) => part.fields ?? []))].filter((f) => !kept.has(f));
  const dropTools = skipped.flatMap((part) => part.tools ?? []);
  return {
    def: { ...def, tools: def.tools.filter((tool) => !dropTools.includes(tool)) },
    only: skipped.length
      ? `Người dùng CHỈ cần: ${chosen.map((part) => part.label).join('; ')}. KHÔNG làm: ${skipped.map((part) => part.label).join('; ')}` +
        (dropFields.length ? ` (để ${dropFields.join(', ')} là mảng rỗng).` : '.')
      : null,
    trim: (output) => output && { ...output, ...Object.fromEntries(dropFields.map((field) => [field, []])) },
  };
}

module.exports = { text, list, narrow, plain, VOICE };
