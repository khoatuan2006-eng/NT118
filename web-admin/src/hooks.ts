import { useCallback, useEffect, useRef, useState } from 'react';
import { api, ApiError } from './api';
import type { Page } from './types';

type Query = Record<string, string | number | boolean | null | undefined>;

/**
 * Tải dữ liệu một lần theo path + query. Khi tải lại vẫn giữ dữ liệu cũ (trang mờ đi chứ không nháy trống).
 * path = null thì không tải.
 */
export function useApi<T>(path: string | null, query?: Query) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const [loading, setLoading] = useState(Boolean(path));
  const [version, setVersion] = useState(0);
  const key = path ? `${path}?${JSON.stringify(query ?? {})}` : null;

  useEffect(() => {
    if (!path) return;
    const controller = new AbortController();
    setLoading(true);
    api<T>(path, { query, signal: controller.signal })
      .then((result) => {
        setData(result);
        setError(null);
      })
      .catch((err) => {
        if (controller.signal.aborted) return;
        setError(err instanceof ApiError ? err : new ApiError(0, 'NETWORK', 'Không kết nối được máy chủ.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- key gồm path + query
  }, [key, version]);

  const reload = useCallback(() => setVersion((v) => v + 1), []);
  return { data, error, loading, reload, setData };
}

/** Danh sách phân trang bằng cursor với nút "Tải thêm". Đổi query thì tải lại từ đầu. */
export function usePaged<T>(path: string, query: Query = {}) {
  const [items, setItems] = useState<T[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiError | null>(null);
  const [version, setVersion] = useState(0);
  const key = `${path}?${JSON.stringify(query)}`;
  const generation = useRef(0);

  const load = useCallback(
    async (after: string | null, replace: boolean) => {
      const mine = ++generation.current;
      setLoading(true);
      try {
        const page = await api<Page<T>>(path, { query: { ...query, cursor: after } });
        if (mine !== generation.current) return;
        setItems((prev) => (replace ? page.items : [...prev, ...page.items]));
        setCursor(page.nextCursor);
        setHasMore(page.hasMore);
        setError(null);
      } catch (err) {
        if (mine !== generation.current) return;
        setError(err instanceof ApiError ? err : new ApiError(0, 'NETWORK', 'Không kết nối được máy chủ.'));
      } finally {
        if (mine === generation.current) setLoading(false);
      }
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps -- key gồm path + query
    [key],
  );

  useEffect(() => {
    load(null, true);
  }, [load, version]);

  return {
    items,
    setItems,
    hasMore,
    loading,
    error,
    loadMore: () => cursor && load(cursor, false),
    reload: () => setVersion((v) => v + 1),
  };
}

/** Giá trị trễ (ô tìm kiếm): chỉ gọi API khi người dùng ngừng gõ. */
export function useDebounced<T>(value: T, ms = 350) {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const id = setTimeout(() => setDebounced(value), ms);
    return () => clearTimeout(id);
  }, [value, ms]);
  return debounced;
}

/** Theo dõi bề rộng phần tử (biểu đồ co giãn theo khung). */
export function useWidth<E extends HTMLElement>() {
  const ref = useRef<E | null>(null);
  const [width, setWidth] = useState(0);
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const observer = new ResizeObserver(([entry]) => setWidth(Math.floor(entry.contentRect.width)));
    observer.observe(el);
    return () => observer.disconnect();
  }, []);
  return [ref, width] as const;
}
