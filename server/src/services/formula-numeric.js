/**
 * Kiểm tra đẳng thức LaTeX bằng cách thay số ngẫu nhiên vào các vế.
 * Chỉ hiểu phần LaTeX phổ biến ở phổ thông: + - · ×, \frac, ^, \sqrt, ngoặc, |x|, chỉ số dưới,
 * chữ cái Hy Lạp, \pi, e và các hàm sin, cos, tan, ln, log… Gặp ký hiệu khác (∑, ∫, lim, ≤…) thì bỏ qua (trả null),
 * vì kết luận sai còn tệ hơn không kết luận.
 */

class Unsupported extends Error {}

const IGNORED = new Set([
  'left',
  'right',
  'displaystyle',
  'textstyle',
  'big',
  'Big',
  'bigg',
  'Bigg',
  'bigl',
  'bigr',
  'Bigl',
  'Bigr',
  'quad',
  'qquad',
  ',',
  ';',
  ':',
  '!',
  ' ',
]);

const GREEK = new Set([
  'alpha',
  'beta',
  'gamma',
  'delta',
  'epsilon',
  'varepsilon',
  'zeta',
  'eta',
  'theta',
  'vartheta',
  'kappa',
  'lambda',
  'mu',
  'nu',
  'xi',
  'rho',
  'sigma',
  'tau',
  'phi',
  'varphi',
  'chi',
  'psi',
  'omega',
  'Gamma',
  'Delta',
  'Theta',
  'Lambda',
  'Xi',
  'Sigma',
  'Phi',
  'Psi',
  'Omega',
]);

const FUNCS = {
  sin: Math.sin,
  cos: Math.cos,
  tan: Math.tan,
  cot: (x) => 1 / Math.tan(x),
  sec: (x) => 1 / Math.cos(x),
  csc: (x) => 1 / Math.sin(x),
  arcsin: Math.asin,
  arccos: Math.acos,
  arctan: Math.atan,
  sinh: Math.sinh,
  cosh: Math.cosh,
  tanh: Math.tanh,
  ln: Math.log,
  lg: Math.log10,
  log: Math.log10,
  exp: Math.exp,
};

const ALIASES = { cdot: '*', times: '*', div: '/', dfrac: 'frac', tfrac: 'frac' };

function tokenize(src) {
  const out = [];
  let i = 0;
  while (i < src.length) {
    const c = src[i];
    if (/\s/.test(c) || c === '~') {
      i++;
    } else if (c === '\\') {
      const m = /^\\([a-zA-Z]+|[^a-zA-Z])/.exec(src.slice(i));
      if (!m) throw new Unsupported('\\');
      i += m[0].length;
      const name = ALIASES[m[1]] ?? m[1];
      if (IGNORED.has(name)) continue;
      out.push(name === '*' || name === '/' ? { t: name } : { t: 'cmd', v: name });
    } else if (/[0-9.]/.test(c)) {
      const m = /^(\d+\.?\d*|\.\d+)/.exec(src.slice(i));
      if (!m) throw new Unsupported(c);
      out.push({ t: 'num', v: m[1] });
      i += m[1].length;
    } else if (/[a-zA-Z]/.test(c)) {
      out.push({ t: 'var', v: c });
      i++;
    } else if ('+-*/^_()[]{}=|'.includes(c)) {
      out.push({ t: c });
      i++;
    } else {
      throw new Unsupported(c);
    }
  }
  return out;
}

/** Dịch LaTeX thành danh sách hàm, mỗi vế của đẳng thức một hàm (env) => số. */
function compile(latex) {
  const tokens = tokenize(latex);
  const vars = new Set();
  let pos = 0;
  const peek = () => tokens[pos];
  const next = () => tokens[pos++];
  const expect = (t) => {
    if (peek()?.t !== t) throw new Unsupported(t);
    return next();
  };
  const startsPrimary = (tok) => tok && ['num', 'var', 'cmd', '(', '[', '{'].includes(tok.t);
  const isFunc = (tok) => tok?.t === 'cmd' && tok.v in FUNCS;

  function expr() {
    let node = term();
    while (peek()?.t === '+' || peek()?.t === '-') {
      const op = next().t;
      const left = node;
      const right = term();
      node = op === '+' ? (env) => left(env) + right(env) : (env) => left(env) - right(env);
    }
    return node;
  }

  function term() {
    let node = signed();
    for (;;) {
      const tok = peek();
      let right;
      let divide = false;
      if (tok?.t === '*' || tok?.t === '/') {
        divide = next().t === '/';
        right = signed();
      } else if (startsPrimary(tok)) {
        right = power(); // nhân ngầm: 2x, ab, x(y+1)
      } else {
        return node;
      }
      const left = node;
      node = divide ? (env) => left(env) / right(env) : (env) => left(env) * right(env);
    }
  }

  function signed() {
    if (peek()?.t === '-') {
      next();
      const inner = signed();
      return (env) => -inner(env);
    }
    if (peek()?.t === '+') {
      next();
      return signed();
    }
    return power();
  }

  function power() {
    const base = primary();
    if (peek()?.t !== '^') return base;
    next();
    const exponent = arg();
    return (env) => base(env) ** exponent(env);
  }

  /** Đối số của ^, \frac, \sqrt: {…} hoặc đúng một ký hiệu (x^23 là x² · 3 như LaTeX). */
  function arg() {
    const tok = peek();
    if (tok?.t === '{') {
      next();
      const inner = expr();
      expect('}');
      return inner;
    }
    if (tok?.t === 'num' && tok.v.length > 1) {
      tokens[pos] = { t: 'num', v: tok.v.slice(1) };
      const digit = Number(tok.v[0]);
      if (Number.isNaN(digit)) throw new Unsupported(tok.v);
      return () => digit;
    }
    if (tok?.t === 'num' || tok?.t === 'var' || tok?.t === 'cmd') return primary();
    throw new Unsupported('arg');
  }

  function variable(name) {
    let full = name;
    if (peek()?.t === '_') {
      next();
      if (peek()?.t === '{') {
        next();
        let depth = 1;
        let sub = '';
        while (depth > 0) {
          const tok = next();
          if (!tok) throw new Unsupported('_');
          if (tok.t === '{') depth++;
          if (tok.t === '}') depth--;
          if (depth > 0) sub += tok.v ?? tok.t;
        }
        full += '_' + sub;
      } else {
        const tok = next();
        if (!tok || !['num', 'var', 'cmd'].includes(tok.t)) throw new Unsupported('_');
        full += '_' + tok.v;
      }
    }
    vars.add(full);
    return (env) => env[full];
  }

  function group(close) {
    const inner = expr();
    expect(close);
    return inner;
  }

  function primary() {
    const tok = next();
    if (!tok) throw new Unsupported('end');
    switch (tok.t) {
      case 'num': {
        const value = Number(tok.v);
        return () => value;
      }
      case 'var':
        if (peek()?.t !== '_') {
          if (tok.v === 'e') return () => Math.E;
          if (tok.v === 'i') throw new Unsupported('i'); // có thể là số ảo
        }
        return variable(tok.v);
      case '(':
        return group(')');
      case '[':
        return group(']');
      case '{':
        return group('}');
      case '|': {
        const inner = group('|');
        return (env) => Math.abs(inner(env));
      }
      case 'cmd':
        return command(tok.v);
      default:
        throw new Unsupported(tok.t);
    }
  }

  function command(name) {
    if (name === 'frac') {
      const top = arg();
      const bottom = arg();
      return (env) => top(env) / bottom(env);
    }
    if (name === 'sqrt') {
      let degree = null;
      if (peek()?.t === '[') {
        next();
        degree = group(']');
      }
      const inner = arg();
      return degree ? (env) => inner(env) ** (1 / degree(env)) : (env) => Math.sqrt(inner(env));
    }
    if (name === 'pi') return () => Math.PI;
    if (GREEK.has(name)) return variable(name);
    if (name in FUNCS) return func(name);
    throw new Unsupported(name);
  }

  /** \sin x, \sin^2 x, \sin(2x), \log_2 x… Đối số không ngoặc kéo tới phép cộng/trừ hoặc hàm kế tiếp. */
  function func(name) {
    const f = FUNCS[name];
    let exponent = null;
    let base = null;
    if (name === 'log' && peek()?.t === '_') {
      next();
      base = arg();
    }
    if (peek()?.t === '^') {
      next();
      exponent = arg();
    }
    let x;
    if (peek()?.t === '(' || peek()?.t === '{') {
      x = primary();
    } else {
      x = power();
      while (startsPrimary(peek()) && !isFunc(peek())) {
        const left = x;
        const right = power();
        x = (env) => left(env) * right(env);
      }
    }
    const apply = base ? (env) => Math.log(x(env)) / Math.log(base(env)) : (env) => f(x(env));
    return exponent ? (env) => apply(env) ** exponent(env) : apply;
  }

  const sides = [expr()];
  while (peek()?.t === '=') {
    next();
    sides.push(expr());
  }
  if (pos < tokens.length) throw new Unsupported(peek().t);
  return { sides, vars: [...vars] };
}

/**
 * Thay số ngẫu nhiên (0,6 đến 2,4, để căn và logarit xác định) vào mọi vế.
 * Trả null khi không kiểm tra được (không có dấu =, ký hiệu chưa hỗ trợ, gần như mọi lần thử ra NaN).
 * @returns {{holds: true, hasVariables: boolean, trials: number} | {holds: false, hasVariables: boolean, sample: object, values: number[]} | null}
 */
function numericIdentity(latex, { trials = 8, random = Math.random } = {}) {
  let compiled;
  try {
    compiled = compile(String(latex ?? ''));
  } catch (error) {
    if (error instanceof Unsupported) return null;
    throw error;
  }
  const { sides, vars } = compiled;
  if (sides.length < 2) return null;
  const hasVariables = vars.length > 0;
  const rounds = hasVariables ? trials : 1;
  let valid = 0;
  for (let k = 0; k < rounds; k++) {
    const env = {};
    for (const name of vars) env[name] = 0.6 + random() * 1.8;
    const values = sides.map((side) => side(env));
    if (!values.every(Number.isFinite)) continue;
    valid++;
    const bad = values.findIndex(
      (v) => Math.abs(v - values[0]) > 1e-9 * Math.max(1, Math.abs(v), Math.abs(values[0])),
    );
    if (bad > 0) return { holds: false, hasVariables, sample: env, values: [values[0], values[bad]] };
  }
  if (valid < Math.min(3, rounds)) return null;
  return { holds: true, hasVariables, trials: valid };
}

module.exports = { numericIdentity, compile, Unsupported };
