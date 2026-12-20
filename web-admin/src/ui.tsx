import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  type ButtonHTMLAttributes,
  type ReactNode,
} from 'react';
import type { ApiError } from './api';
import { fmtCompact } from './format';

// ---------- Khung trang ----------

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: ReactNode; actions?: ReactNode }) {
  return (
    <header className="page-header">
      <div>
        <h1>{title}</h1>
        {subtitle && <p className="muted">{subtitle}</p>}
      </div>
      {actions && <div className="page-actions">{actions}</div>}
    </header>
  );
}

export function Card({
  title,
  subtitle,
  actions,
  children,
  className = '',
  busy = false,
}: {
  title?: ReactNode;
  subtitle?: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
  className?: string;
  busy?: boolean;
}) {
  return (
    <section className={`card ${busy ? 'is-busy' : ''} ${className}`} aria-busy={busy || undefined}>
      {(title || actions) && (
        <div className="card-head">
          <div>
            {title && <h2>{title}</h2>}
            {subtitle && <p className="muted small">{subtitle}</p>}
          </div>
          {actions && <div className="card-actions">{actions}</div>}
        </div>
      )}
      {children}
    </section>
  );
}

/** Ô KPI: nhãn, giá trị (tự rút gọn), ghi chú phụ. tone chỉ dùng cho trạng thái kèm biểu tượng + chữ. */
export function StatTile({
  label,
  value,
  display,
  note,
  status,
}: {
  label: string;
  value?: number;
  display?: string;
  note?: ReactNode;
  status?: { tone: 'good' | 'warning' | 'critical'; text: string };
}) {
  return (
    <div className="stat">
      <div className="stat-label">{label}</div>
      <div className="stat-value">{display ?? fmtCompact(value ?? 0)}</div>
      {status && <StatusTag tone={status.tone}>{status.text}</StatusTag>}
      {note && <div className="stat-note">{note}</div>}
    </div>
  );
}

const STATUS_ICON = { good: '✓', warning: '!', critical: '×', neutral: '•' } as const;

/** Trạng thái luôn có biểu tượng + chữ, không chỉ dựa vào màu. */
export function StatusTag({ tone, children }: { tone: keyof typeof STATUS_ICON; children: ReactNode }) {
  return (
    <span className={`status status-${tone}`}>
      <span className="status-icon" aria-hidden="true">
        {STATUS_ICON[tone]}
      </span>
      {children}
    </span>
  );
}

export function Badge({ children, kind = 'neutral' }: { children: ReactNode; kind?: 'neutral' | 'accent' | 'outline' }) {
  return <span className={`badge badge-${kind}`}>{children}</span>;
}

export function Button({
  variant = 'default',
  busy = false,
  children,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: 'default' | 'primary' | 'danger' | 'ghost'; busy?: boolean }) {
  return (
    <button
      type="button"
      {...rest}
      className={`btn btn-${variant} ${rest.className ?? ''}`}
      disabled={rest.disabled || busy}
    >
      {busy && <span className="spinner" aria-hidden="true" />}
      {children}
    </button>
  );
}

export function ErrorBox({ error, onRetry }: { error: ApiError | null; onRetry?: () => void }) {
  if (!error) return null;
  return (
    <div className="error-box" role="alert">
      <StatusTag tone="critical">Lỗi</StatusTag>
      <span>{error.message}</span>
      {error.requestId && <code className="muted small">#{error.requestId.slice(0, 8)}</code>}
      {onRetry && (
        <Button variant="ghost" onClick={onRetry}>
          Thử lại
        </Button>
      )}
    </div>
  );
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="empty">{children}</p>;
}

export function Loading({ label = 'Đang tải…' }: { label?: string }) {
  return (
    <p className="loading">
      <span className="spinner" aria-hidden="true" /> {label}
    </p>
  );
}

export function LoadMore({ hasMore, loading, onClick }: { hasMore: boolean; loading: boolean; onClick: () => void }) {
  if (!hasMore) return null;
  return (
    <div className="load-more">
      <Button onClick={onClick} busy={loading}>
        Tải thêm
      </Button>
    </div>
  );
}

/** Nút chọn một trong vài giá trị (vd. 7 ngày / 30 ngày). */
export function Segmented<T extends string | number>({
  value,
  options,
  onChange,
  label,
}: {
  value: T;
  options: { value: T; label: string }[];
  onChange: (value: T) => void;
  label: string;
}) {
  return (
    <div className="segmented" role="radiogroup" aria-label={label}>
      {options.map((o) => (
        <button
          key={String(o.value)}
          type="button"
          role="radio"
          aria-checked={o.value === value}
          className={o.value === value ? 'is-active' : ''}
          onClick={() => onChange(o.value)}
        >
          {o.label}
        </button>
      ))}
    </div>
  );
}

export function Field({ label, hint, children }: { label: string; hint?: ReactNode; children: ReactNode }) {
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      {children}
      {hint && <span className="field-hint">{hint}</span>}
    </label>
  );
}

// ---------- Hộp thoại ----------

export function Modal({
  open,
  title,
  onClose,
  children,
  footer,
  wide = false,
}: {
  open: boolean;
  title: string;
  onClose: () => void;
  children: ReactNode;
  footer?: ReactNode;
  wide?: boolean;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);
  return (
    <dialog ref={ref} className={`modal ${wide ? 'modal-wide' : ''}`} onClose={onClose} onCancel={onClose}>
      <div className="modal-head">
        <h2>{title}</h2>
        <button type="button" className="icon-btn" aria-label="Đóng" onClick={onClose}>
          ×
        </button>
      </div>
      <div className="modal-body">{children}</div>
      {footer && <div className="modal-foot">{footer}</div>}
    </dialog>
  );
}

type ConfirmOptions = { title: string; message: ReactNode; confirmLabel: string; danger?: boolean };

/** const confirm = useConfirm(); if (await confirm({...})) { ... } */
export function useConfirm() {
  const [pending, setPending] = useState<(ConfirmOptions & { resolve: (ok: boolean) => void }) | null>(null);
  const confirm = useCallback(
    (options: ConfirmOptions) => new Promise<boolean>((resolve) => setPending({ ...options, resolve })),
    [],
  );
  const close = (ok: boolean) => {
    pending?.resolve(ok);
    setPending(null);
  };
  const dialog = (
    <Modal
      open={Boolean(pending)}
      title={pending?.title ?? ''}
      onClose={() => close(false)}
      footer={
        <>
          <Button onClick={() => close(false)}>Hủy</Button>
          <Button variant={pending?.danger ? 'danger' : 'primary'} onClick={() => close(true)} autoFocus>
            {pending?.confirmLabel}
          </Button>
        </>
      }
    >
      {pending?.message}
    </Modal>
  );
  return [confirm, dialog] as const;
}

// ---------- Thông báo nhanh ----------

type Toast = { id: number; text: string; tone: 'good' | 'critical' };
const ToastContext = createContext<(text: string, tone?: Toast['tone']) => void>(() => {});

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);
  const push = useCallback((text: string, tone: Toast['tone'] = 'good') => {
    const id = Date.now() + Math.random();
    setToasts((list) => [...list, { id, text, tone }]);
    setTimeout(() => setToasts((list) => list.filter((t) => t.id !== id)), 4500);
  }, []);
  return (
    <ToastContext.Provider value={push}>
      {children}
      <div className="toasts" role="status" aria-live="polite">
        {toasts.map((t) => (
          <div key={t.id} className="toast">
            <StatusTag tone={t.tone}>{t.tone === 'good' ? 'Xong' : 'Lỗi'}</StatusTag>
            <span>{t.text}</span>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

export const useToast = () => useContext(ToastContext);

/** Chạy một thao tác ghi: báo thành công/lỗi bằng toast, trả về kết quả (hoặc undefined nếu lỗi). */
export function useAction() {
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);
  const run = useCallback(
    async <T,>(key: string, fn: () => Promise<T>, success?: string): Promise<T | undefined> => {
      setBusy(key);
      try {
        const result = await fn();
        if (success) toast(success);
        return result;
      } catch (err) {
        toast((err as Error).message || 'Thao tác thất bại.', 'critical');
        return undefined;
      } finally {
        setBusy(null);
      }
    },
    [toast],
  );
  return { busy, run };
}

/** Ảnh avatar Google (hoặc chữ cái đầu). */
export function Avatar({ name, url, size = 28 }: { name: string; url?: string | null; size?: number }) {
  const [broken, setBroken] = useState(false);
  if (url && !broken) {
    return (
      <img
        className="avatar"
        src={url}
        alt=""
        width={size}
        height={size}
        referrerPolicy="no-referrer"
        onError={() => setBroken(true)}
      />
    );
  }
  return (
    <span className="avatar avatar-fallback" style={{ width: size, height: size }} aria-hidden="true">
      {(name.trim()[0] ?? '?').toUpperCase()}
    </span>
  );
}
