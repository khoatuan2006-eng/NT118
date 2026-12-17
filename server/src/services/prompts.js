function noteBlock(note) {
  if (!note || typeof note !== 'object') return '';
  const title = typeof note.title === 'string' ? note.title.trim() : '';
  const content = typeof note.content === 'string' ? note.content : '';
  if (!title && !content.trim()) return '';
  return `Ghi chú của người dùng:\n"""\n${title ? `# ${title}\n\n` : ''}${content}\n"""\n\n`;
}

function chat({ message, note }) {
  const context = noteBlock(note);
  const prompt = context ? `${context}Câu hỏi: ${message}` : message;
  return { prompt, output: 'reply' };
}

const SUMMARY_STYLES = {
  bullet_points: 'một câu ý chính, sau đó 3–7 gạch đầu dòng các ý quan trọng',
  brief: 'một đoạn ngắn 2–3 câu nêu ý chính',
  study_guide:
    'đề cương ôn tập gồm các mục: khái niệm chính, công thức cần nhớ, lỗi hay gặp, 3 câu hỏi tự kiểm tra',
};

function summarize({ title, content, style = 'bullet_points' }) {
  const prompt =
    `${noteBlock({ title, content })}` +
    `Tóm tắt ghi chú trên để ôn tập: ${SUMMARY_STYLES[style]}, ` +
    'giữ lại các công thức chính (viết trong $$...$$). Không thêm kiến thức ngoài ghi chú.';
  return { prompt, output: 'summary' };
}

function explain({ latex, context }) {
  const prompt =
    `Giải thích công thức sau${context ? ` (trong bài "${context}")` : ''}:\n\n$$${latex}$$\n\n` +
    'Trình bày: 1) công thức nói về điều gì, 2) ý nghĩa từng ký hiệu, 3) một ví dụ áp dụng ngắn có số cụ thể.';
  return { prompt, output: 'explanation' };
}

function check({ latex, uncertain }) {
  return {
    prompt:
      'Kiểm tra LaTeX nhận diện từ chữ viết tay. Chỉ sửa lỗi ký hiệu rõ ràng, giữ nguyên ý nghĩa. ' +
      'Chỉ trả về LaTeX thô, không giải thích, không dấu $ hay khối mã.\n' +
      JSON.stringify({ latex, uncertain }),
    output: 'corrected',
  };
}

module.exports = { chat, summarize, explain, check };
