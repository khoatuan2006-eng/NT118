// Kiểm tra công thức: bộ thay số và cách ghép kết quả Gemini với kết quả thay số.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { numericIdentity } = require('../../src/services/formula-numeric');
const {
  checkFormula,
  buildRequest,
  parseReply,
  applyNumericCheck,
  cleanLatex,
} = require('../../src/services/formula-check');

test('Thay số: hằng đẳng thức đúng', () => {
  for (const latex of [
    '(a+b)^2=a^2+2ab+b^2',
    '\\sin^2 x+\\cos^2 x=1',
    'x_1^2-x_2^2=(x_1-x_2)(x_1+x_2)',
    '\\sin 2x = 2\\sin x\\cos x',
    '\\left(\\alpha+\\beta\\right)^{2}=\\alpha^2+2\\alpha\\beta+\\beta^2',
    'e^{\\ln x}=x',
    '\\sqrt[3]{x^3}=x',
    '\\frac{a}{b}\\cdot\\frac{b}{c}=\\frac{a}{c}',
  ]) {
    const result = numericIdentity(latex);
    assert.equal(result?.holds, true, latex);
    assert.equal(result.hasVariables, true, latex);
  }
});

test('Thay số: đẳng thức sai và phép tính sai', () => {
  const wrong = numericIdentity('(a+b)^2=a^2+b^2');
  assert.equal(wrong.holds, false);
  assert.deepEqual(Object.keys(wrong.sample).sort(), ['a', 'b']);
  assert.equal(wrong.values.length, 2);

  const arithmetic = numericIdentity('2+3=6');
  assert.deepEqual(arithmetic, { holds: false, hasVariables: false, sample: {}, values: [5, 6] });
  assert.equal(numericIdentity('\\frac{1}{2}+\\frac13=\\frac{5}{6}').holds, true);
  assert.equal(numericIdentity('\\log_2 8=3').holds, true);
});

test('Thay số: theo quy ước LaTeX x^23 là x² · 3', () => {
  assert.equal(numericIdentity('x^23 = 3x^2').holds, true);
  assert.equal(numericIdentity('\\frac12 \\cdot 4 = 2').holds, true);
});

test('Thay số: bỏ qua khi không có dấu bằng hoặc có ký hiệu chưa hỗ trợ', () => {
  for (const latex of [
    'x^2',
    '\\sum_{i=1}^n i = n',
    'a \\le b',
    '\\int_0^1 x dx = \\frac12',
    'i^2=-1',
    'x=\\{1\\}',
    '',
  ]) {
    assert.equal(numericIdentity(latex), null, latex);
  }
});

test('Thay số: π, e và hàm là hằng, không phải biến', () => {
  assert.deepEqual(numericIdentity('\\pi = 3.14').hasVariables, false);
  assert.equal(numericIdentity('\\pi = 3.14').holds, false);
  assert.equal(numericIdentity('\\cos 0 = 1').holds, true);
});

test('buildRequest gửi ảnh, chuỗi đánh dấu, ngữ cảnh và yêu cầu JSON', () => {
  const request = buildRequest({
    latex: '\\frac{a}{b}',
    marked: '\\frac{a}{⟦b|0.42⟧}',
    uncertain: ['b'],
    image: { mimeType: 'image/png', data: 'AAAA' },
    context: 'Phân số',
  });
  const [image, text] = request.contents[0].parts;
  assert.deepEqual(image, { inlineData: { mimeType: 'image/png', data: 'AAAA' } });
  const input = JSON.parse(text.text.slice(text.text.indexOf('{')));
  assert.deepEqual(input, { latex: '\\frac{a}{b}', marked: '\\frac{a}{⟦b|0.42⟧}', context: 'Phân số' });
  assert.equal(request.generationConfig.responseMimeType, 'application/json');
  assert.ok(request.generationConfig.responseSchema.required.includes('meaning'));
  assert.match(request.systemInstruction, /Bước 2/);

  const old = buildRequest({ latex: 'x^2', uncertain: ['2'] });
  assert.equal(old.contents[0].parts.length, 1, 'không có ảnh');
  assert.match(old.contents[0].parts[0].text, /"uncertain":\["2"\]/);
});

test('parseReply làm sạch LaTeX và bỏ giá trị lạ', () => {
  const parts = [
    { text: 'suy nghĩ', thought: true },
    {
      text: JSON.stringify({
        recognized: '$$x^2$$',
        recognitionChanges: ['2 → 3', '', 5],
        kind: 'la',
        meaning: 'correct',
        issues: [{ part: 'x', problem: '', suggestion: '' }],
        correctFormula: 'y',
        note: '  Hàm bậc hai.  ',
      }),
    },
  ];
  assert.deepEqual(parseReply(parts, 'x^3'), {
    corrected: 'x^2',
    recognitionChanges: ['2 → 3'],
    kind: 'expression',
    meaning: 'correct',
    issues: [],
    correctFormula: '',
    note: 'Hàm bậc hai.',
  });
  assert.equal(parseReply([{ text: '{"recognized":"x"}' }], 'x').note, '', 'thiếu note thì để rỗng');
  assert.throws(
    () => parseReply([{ text: 'không phải JSON' }], 'x'),
    (err) => err.status === 502 && /JSON/.test(err.internalMessage),
  );
  assert.equal(cleanLatex('```latex\nx+1\n```'), 'x+1');
});

const base = {
  corrected: '(a+b)^2=a^2+b^2',
  recognitionChanges: [],
  kind: 'identity',
  meaning: 'correct',
  issues: [],
  correctFormula: '',
  note: 'AI cho là đúng.',
};

test('Thay số thấy sai thì báo sai, kể cả khi AI nói đúng', () => {
  const result = applyNumericCheck(base);
  assert.equal(result.meaning, 'incorrect');
  assert.equal(result.numericCheck.holds, false);
  assert.match(result.numericCheck.detail, /^Với a = .*, b = .*: các vế ra .* và .*, không bằng nhau\.$/);
  assert.match(result.note, /không bằng nhau/, 'lý do của AI mâu thuẫn với kết luận nên bị thay');
});

test('Thay số thấy đúng mà AI nói sai thì để "không rõ"', () => {
  const result = applyNumericCheck({
    ...base,
    corrected: '(a+b)^2=a^2+2ab+b^2',
    meaning: 'incorrect',
    issues: [{ part: '2ab', problem: 'thừa', suggestion: '' }],
  });
  assert.equal(result.meaning, 'unknown');
  assert.equal(result.issues.length, 1);
  assert.equal(result.numericCheck.holds, true);

  const agreed = applyNumericCheck({ ...base, corrected: '(a+b)^2=a^2+2ab+b^2', meaning: 'unknown' });
  assert.equal(agreed.meaning, 'correct');
});

test('Không thay số cho phương trình hay công thức có biến', () => {
  for (const kind of ['equation', 'formula']) {
    const result = applyNumericCheck({ ...base, corrected: 'v = \\frac{s}{t}', kind, meaning: 'correct' });
    assert.equal(result.numericCheck, null);
    assert.equal(result.meaning, 'correct');
  }
  const arithmetic = applyNumericCheck({ ...base, corrected: '2+2=5', kind: 'equation' });
  assert.equal(arithmetic.meaning, 'incorrect', 'không có biến thì vẫn tính được');
});

test('checkFormula ở chế độ thử không gọi Gemini', async () => {
  const meta = {};
  const result = await checkFormula({ mock: true }, { latex: '1+1=2', uncertain: [] }, meta);
  assert.equal(meta.model, 'mock');
  assert.equal(result.corrected, '1+1=2');
  assert.equal(result.meaning, 'correct');
});

test('Định nghĩa: nhận loại definition và không thay số', () => {
  const parts = [
    {
      text: JSON.stringify({
        recognized: 'X=[x_{1},x_{2},x_{3}]^{T}',
        recognitionChanges: [],
        kind: 'definition',
        meaning: 'correct',
        issues: [],
        correctFormula: '',
        note: 'Định nghĩa vectơ cột X gồm ba thành phần.',
      }),
    },
  ];
  const result = applyNumericCheck(parseReply(parts, 'X'));
  assert.equal(result.kind, 'definition');
  assert.equal(result.meaning, 'correct');
  assert.equal(result.note, 'Định nghĩa vectơ cột X gồm ba thành phần.');
  assert.equal(result.numericCheck, null);
});

test('Thay số thấy đúng khi AI chưa kết luận thì thay lý do', () => {
  const result = applyNumericCheck({
    ...base,
    corrected: '\\sin^2 x+\\cos^2 x=1',
    meaning: 'unknown',
    note: 'Thiếu thông tin.',
  });
  assert.equal(result.meaning, 'correct');
  assert.match(result.note, /luôn bằng nhau/);
});
