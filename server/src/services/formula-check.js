/**
 * Kiểm tra công thức nhận dạng từ chữ viết tay, gồm hai bước tách biệt:
 * 1) đọc lại chữ viết (so ảnh với LaTeX, ưu tiên các ký hiệu mô hình không chắc),
 * 2) đánh giá ý nghĩa toán học của đúng thứ người dùng đã viết.
 * Gemini trả JSON theo responseSchema; với hằng đẳng thức, máy chủ thay số để kiểm tra lại.
 */

const { GeminiError } = require('../gemini');
const { numericIdentity } = require('./formula-numeric');

const KINDS = ['identity', 'formula', 'definition', 'equation', 'expression'];
const MEANINGS = ['correct', 'incorrect', 'unknown'];

const SYSTEM = `Bạn kiểm tra công thức do học sinh, sinh viên viết tay trong ứng dụng ghi chú NoteCraft. Làm hai bước tách biệt.

Bước 1 – Đọc lại chữ viết tay (trường recognized):
- Mô hình trên điện thoại đã chuyển chữ viết tay thành LaTeX. Trong "marked", đoạn ⟦ký hiệu|p⟧ là chỗ mô hình không chắc (p là độ tự tin của mô hình, từ 0 đến 1). Nếu không có "marked", "uncertain" liệt kê các ký hiệu mô hình không chắc.
- Nếu có ảnh, so từng ký hiệu với ảnh và sửa những chỗ mô hình đọc sai. Không có ảnh thì chỉ sửa lỗi nhận dạng hiển nhiên (thiếu ngoặc, ký hiệu vô nghĩa, LaTeX hỏng).
- recognized phải là ĐÚNG thứ người dùng đã viết, kể cả khi công thức đó sai về toán học. Không sửa nội dung toán học ở bước này.
- recognitionChanges: mỗi thay đổi một dòng ngắn, ví dụ "b → 6 (trong ảnh là số 6)". Không đổi gì thì để mảng rỗng.

Bước 2 – Đánh giá ý nghĩa của recognized:
- kind: "identity" nếu là đẳng thức phải đúng với mọi giá trị của biến (hằng đẳng thức, biến đổi đại số hoặc lượng giác, kết quả rút gọn); "formula" nếu là công thức hoặc định luật đã biết (định lý Pythagore, công thức nghiệm, định luật Ohm…); "definition" nếu là định nghĩa hoặc đặt ký hiệu (X = [x_1, x_2]^T, đặt t = x^2, f(x) = 2x + 1); "equation" nếu là phương trình hoặc hệ cần giải; "expression" nếu không có dấu bằng.
- meaning: "correct" nếu đúng; "incorrect" nếu sai (sai dấu, sai hệ số, sai số mũ, nhầm công thức, hai vế không bằng nhau…); "unknown" nếu không đủ thông tin để kết luận (phương trình chưa biết đề, biểu thức đơn lẻ).
- Với "definition": "correct" nếu cách viết hợp lệ và hợp với quy ước thường dùng (định nghĩa không có đúng sai về nội dung); "incorrect" nếu viết sai quy ước hoặc mâu thuẫn với ngữ cảnh (ngoặc không khớp, chuyển vị đặt sai chỗ…).
- Dùng ngữ cảnh (tiêu đề ghi chú) để biết môn học và quy ước ký hiệu. Không chắc thì chọn "unknown", không đoán.
- issues: mỗi lỗi gồm part (đoạn LaTeX bị sai, chép nguyên văn từ recognized), problem (sai thế nào, một câu tiếng Việt), suggestion (nên viết thế nào). Khi meaning là "correct" hoặc "unknown" thì để issues rỗng.
- correctFormula: LaTeX của công thức đúng khi meaning là "incorrect", các trường hợp khác để chuỗi rỗng.
- note: luôn có, một đến hai câu tiếng Việt cho người dùng: công thức nói về điều gì và vì sao kết luận như vậy. Khi "unknown", nói rõ còn thiếu thông tin gì để kết luận.
- Mọi LaTeX là chuỗi thô, không có dấu $, không có khối mã.`;

const RESPONSE_SCHEMA = {
  type: 'OBJECT',
  properties: {
    recognized: { type: 'STRING' },
    recognitionChanges: { type: 'ARRAY', items: { type: 'STRING' } },
    kind: { type: 'STRING', enum: KINDS },
    meaning: { type: 'STRING', enum: MEANINGS },
    issues: {
      type: 'ARRAY',
      items: {
        type: 'OBJECT',
        properties: {
          part: { type: 'STRING' },
          problem: { type: 'STRING' },
          suggestion: { type: 'STRING' },
        },
        required: ['part', 'problem', 'suggestion'],
      },
    },
    correctFormula: { type: 'STRING' },
    note: { type: 'STRING' },
  },
  required: ['recognized', 'recognitionChanges', 'kind', 'meaning', 'issues', 'correctFormula', 'note'],
  propertyOrdering: [
    'recognized',
    'recognitionChanges',
    'kind',
    'meaning',
    'issues',
    'correctFormula',
    'note',
  ],
};

/** Bỏ $…$, khối mã và xuống dòng thừa mà model đôi khi vẫn thêm vào LaTeX. */
function cleanLatex(value) {
  let s = typeof value === 'string' ? value.trim() : '';
  const fenced = /```(?:latex|tex)?\s*([\s\S]*?)```/.exec(s);
  if (fenced) s = fenced[1].trim();
  s = s.replace(/^\$+|\$+$/g, '').trim();
  return s.replace(/\s*\n\s*/g, ' ');
}

const text = (value, max) => (typeof value === 'string' ? value.trim().slice(0, max) : '');

function buildRequest({ latex, marked, uncertain, image, context }) {
  const input = {
    latex,
    ...(marked ? { marked } : { uncertain }),
    context: context || null,
  };
  const parts = [];
  if (image) parts.push({ inlineData: { mimeType: image.mimeType, data: image.data } });
  parts.push({
    text:
      (image ? 'Ảnh: chữ viết tay của người dùng (ảnh mô hình nhận dạng đã dùng).\n' : 'Không có ảnh.\n') +
      JSON.stringify(input),
  });
  return {
    systemInstruction: SYSTEM,
    contents: [{ role: 'user', parts }],
    generationConfig: { responseMimeType: 'application/json', responseSchema: RESPONSE_SCHEMA },
  };
}

/** Đọc JSON Gemini trả về và đưa về đúng dạng, bỏ giá trị lạ. */
function parseReply(parts, latex) {
  const raw = parts
    .filter((p) => p.text && !p.thought)
    .map((p) => p.text)
    .join('')
    .trim()
    .replace(/^```(?:json)?\s*|\s*```$/g, '');
  let data;
  try {
    data = JSON.parse(raw);
  } catch (cause) {
    throw new GeminiError('Gemini trả JSON không hợp lệ', 502, { cause });
  }
  if (!data || typeof data !== 'object') throw new GeminiError('Gemini trả JSON không hợp lệ');
  const meaning = MEANINGS.includes(data.meaning) ? data.meaning : 'unknown';
  return {
    corrected: cleanLatex(data.recognized) || latex,
    recognitionChanges: (Array.isArray(data.recognitionChanges) ? data.recognitionChanges : [])
      .map((c) => text(c, 200))
      .filter(Boolean)
      .slice(0, 20),
    kind: KINDS.includes(data.kind) ? data.kind : 'expression',
    meaning,
    issues: (Array.isArray(data.issues) ? data.issues : [])
      .filter((i) => i && typeof i === 'object')
      .map((i) => ({
        part: cleanLatex(i.part).slice(0, 500),
        problem: text(i.problem, 500),
        suggestion: text(i.suggestion, 500),
      }))
      .filter((i) => i.problem)
      .slice(0, 10),
    correctFormula: meaning === 'incorrect' ? cleanLatex(data.correctFormula).slice(0, 4000) : '',
    note: text(data.note, 500),
  };
}

const fmt = (n) => String(Number(n.toPrecision(4)));

/**
 * Thay số để kiểm tra lại kết luận của Gemini. Chỉ áp dụng cho hằng đẳng thức (đúng với mọi giá trị biến)
 * và đẳng thức không có biến: phương trình hay công thức vật lý không bằng nhau với số ngẫu nhiên là bình thường.
 */
function applyNumericCheck(result) {
  const numeric = numericIdentity(result.corrected);
  if (!numeric || (result.kind !== 'identity' && numeric.hasVariables))
    return { ...result, numericCheck: null };
  if (numeric.holds) {
    const detail = numeric.hasVariables
      ? `Thay ${numeric.trials} bộ giá trị ngẫu nhiên: các vế luôn bằng nhau.`
      : 'Tính trực tiếp: các vế bằng nhau.';
    // Số liệu cho thấy đúng mà AI nói sai: không tự kết luận, giữ nhận xét của AI để người dùng tự xem.
    if (result.meaning === 'incorrect') {
      return { ...result, meaning: 'unknown', numericCheck: { holds: true, detail } };
    }
    return {
      ...result,
      meaning: 'correct',
      issues: [],
      correctFormula: '',
      // AI chưa kết luận thì lý do của AI ("thiếu thông tin") không còn đúng nữa.
      note:
        result.meaning === 'unknown'
          ? 'Thay số cho thấy các vế luôn bằng nhau, nên đẳng thức này đúng.'
          : result.note,
      numericCheck: { holds: true, detail },
    };
  }
  const at = Object.entries(numeric.sample)
    .map(([name, value]) => `${name} = ${fmt(value)}`)
    .join(', ');
  const values = numeric.values.map(fmt).join(' và ');
  return {
    ...result,
    meaning: 'incorrect',
    note:
      result.meaning === 'incorrect'
        ? result.note
        : 'Thay số cho thấy các vế không bằng nhau, nên công thức này sai dù nhận xét của AI khác.',
    numericCheck: {
      holds: false,
      detail: `${at ? `Với ${at}: ` : ''}các vế ra ${values}, không bằng nhau.`,
    },
  };
}

/**
 * @param {object} gemini đối tượng từ createGemini()
 * @param {{latex: string, marked?: string|null, uncertain: string[], image?: {mimeType: string, data: string}|null, context?: string|null}} body
 * @param {{model?: string}} meta nhận lại tên model đã trả lời (để ghi nhật ký)
 */
async function checkFormula(gemini, body, meta = {}) {
  let result;
  if (gemini.mock) {
    meta.model = 'mock';
    result = {
      corrected: body.latex,
      recognitionChanges: [],
      kind: 'expression',
      meaning: 'unknown',
      issues: [],
      correctFormula: '',
      note: '',
    };
  } else {
    const reply = await gemini.generateContent(buildRequest(body), { timeoutMs: 60000 });
    meta.model = reply.model;
    result = parseReply(reply.parts, body.latex);
  }
  return applyNumericCheck(result);
}

module.exports = { checkFormula, buildRequest, parseReply, applyNumericCheck, cleanLatex, SYSTEM };
