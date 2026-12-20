import { useState, type FormEvent } from 'react';
import { api } from '../api';
import { useApi } from '../hooks';
import { fmtDateTime, fmtInt } from '../format';
import { Badge, Button, Card, Empty, ErrorBox, Field, Loading, Modal, PageHeader, StatusTag, useAction, useConfirm } from '../ui';
import type { Skill } from '../types';

type Draft = { slug: string; title: string; description: string; promptTemplate: string; isActive: boolean };
const EMPTY: Draft = {
  slug: '',
  title: '',
  description: '',
  promptTemplate: 'Dựa trên ngữ cảnh dưới đây, hãy …\n\n{{input}}',
  isActive: true,
};

export function SkillsPage() {
  const { data, error, loading, reload, setData } = useApi<{ skills: Skill[] }>('/api/v1/admin/skills');
  const { busy, run } = useAction();
  const [confirm, confirmDialog] = useConfirm();
  const [editing, setEditing] = useState<Skill | 'new' | null>(null);
  const [draft, setDraft] = useState<Draft>(EMPTY);

  const open = (skill: Skill | 'new') => {
    setEditing(skill);
    setDraft(skill === 'new' ? EMPTY : { ...skill });
  };
  const replace = (skill: Skill) =>
    setData((prev) => {
      const list = prev?.skills ?? [];
      const exists = list.some((s) => s.id === skill.id);
      return { skills: exists ? list.map((s) => (s.id === skill.id ? skill : s)) : [skill, ...list] };
    });

  async function save(event: FormEvent) {
    event.preventDefault();
    const isNew = editing === 'new';
    const saved = await run(
      'save',
      () =>
        isNew
          ? api<Skill>('/api/v1/admin/skills', { body: draft })
          : api<Skill>(`/api/v1/admin/skills/${(editing as Skill).id}`, { method: 'PATCH', body: draft }),
      isNew ? 'Đã tạo @Skill.' : 'Đã lưu @Skill.',
    );
    if (saved) {
      replace(saved);
      setEditing(null);
    }
  }

  async function toggle(skill: Skill) {
    const saved = await run(skill.id, () =>
      api<Skill>(`/api/v1/admin/skills/${skill.id}`, { method: 'PATCH', body: { isActive: !skill.isActive } }),
    );
    if (saved) replace(saved);
  }

  async function remove(skill: Skill) {
    const ok = await confirm({
      title: 'Xóa @Skill',
      message: (
        <p>
          Xóa vĩnh viễn <code>@{skill.slug}</code>. Ứng dụng sẽ không gợi ý skill này nữa; nếu chỉ muốn tạm ẩn, hãy tắt
          thay vì xóa.
        </p>
      ),
      confirmLabel: 'Xóa',
      danger: true,
    });
    if (!ok) return;
    const done = await run(
      'delete',
      async () => {
        await api(`/api/v1/admin/skills/${skill.id}`, { method: 'DELETE' });
        return true;
      },
      'Đã xóa @Skill.',
    );
    if (done) setData((prev) => ({ skills: (prev?.skills ?? []).filter((s) => s.id !== skill.id) }));
  }

  const set = <K extends keyof Draft>(key: K, value: Draft[K]) => setDraft((d) => ({ ...d, [key]: value }));
  const hasPlaceholder = draft.promptTemplate.includes('{{input}}');

  return (
    <>
      <PageHeader
        title="Kho @Skill"
        subtitle="Mẫu lệnh hệ thống người dùng gọi bằng @tên trong Agent (vd. @chot-bien-ban-hop)."
        actions={
          <Button variant="primary" onClick={() => open('new')}>
            Tạo @Skill
          </Button>
        }
      />
      <ErrorBox error={error} onRetry={reload} />
      {!data && loading && <Loading />}
      {data && (
        <Card busy={loading}>
          {data.skills.length ? (
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>@Skill</th>
                    <th>Trạng thái</th>
                    <th className="num">Lượt dùng 30 ngày</th>
                    <th>Cập nhật</th>
                    <th />
                  </tr>
                </thead>
                <tbody>
                  {data.skills.map((s) => (
                    <tr key={s.id}>
                      <td className="wrap">
                        <button type="button" className="link-btn strong-link" onClick={() => open(s)}>
                          {s.title}
                        </button>
                        <div className="muted small">
                          <code>@{s.slug}</code> {s.description && `· ${s.description}`}
                        </div>
                      </td>
                      <td>
                        {s.isActive ? <StatusTag tone="good">Đang bật</StatusTag> : <StatusTag tone="neutral">Đã tắt</StatusTag>}
                      </td>
                      <td className="num">{fmtInt(s.uses30d)}</td>
                      <td>{fmtDateTime(s.updatedAt)}</td>
                      <td className="row-actions">
                        <Button variant="ghost" onClick={() => toggle(s)} busy={busy === s.id}>
                          {s.isActive ? 'Tắt' : 'Bật'}
                        </Button>
                        <Button variant="ghost" onClick={() => remove(s)}>
                          Xóa
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <Empty>Chưa có @Skill nào.</Empty>
          )}
        </Card>
      )}

      <Modal
        open={editing !== null}
        title={editing === 'new' ? 'Tạo @Skill' : 'Sửa @Skill'}
        onClose={() => setEditing(null)}
        wide
      >
        <form className="form" onSubmit={save}>
          <div className="form-grid">
            <Field label="Slug (tên gọi sau @)" hint="Chữ thường không dấu, số và gạch ngang.">
              <input
                value={draft.slug}
                onChange={(e) => set('slug', e.target.value.toLowerCase())}
                pattern="[a-z0-9]+(-[a-z0-9]+)*"
                minLength={2}
                maxLength={60}
                required
              />
            </Field>
            <Field label="Tiêu đề">
              <input value={draft.title} onChange={(e) => set('title', e.target.value)} maxLength={120} required />
            </Field>
          </div>
          <Field label="Mô tả ngắn (hiện trong app)">
            <input value={draft.description} onChange={(e) => set('description', e.target.value)} maxLength={500} />
          </Field>
          <Field
            label="Mẫu lệnh"
            hint={
              <>
                <code>{'{{input}}'}</code> được thay bằng câu người dùng gõ. Nội dung ghi chú/phòng do Agent tự đọc bằng
                công cụ.{' '}
                {!hasPlaceholder && <Badge kind="outline">Thiếu {'{{input}}'}: câu hỏi sẽ được nối vào cuối</Badge>}
              </>
            }
          >
            <textarea
              rows={10}
              value={draft.promptTemplate}
              onChange={(e) => set('promptTemplate', e.target.value)}
              minLength={10}
              maxLength={20000}
              required
            />
          </Field>
          <label className="check">
            <input type="checkbox" checked={draft.isActive} onChange={(e) => set('isActive', e.target.checked)} /> Bật
            cho người dùng
          </label>
          <div className="modal-foot">
            <Button onClick={() => setEditing(null)}>Hủy</Button>
            <Button type="submit" variant="primary" busy={busy === 'save'}>
              Lưu
            </Button>
          </div>
        </form>
      </Modal>
      {confirmDialog}
    </>
  );
}
