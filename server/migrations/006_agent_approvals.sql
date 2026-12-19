-- Những đề xuất (giao việc, nhắc, sửa) người dùng đã duyệt trong một kết quả agent.
-- NULL: chưa duyệt hoặc kết quả không có đề xuất. Dùng để người được giao việc thấy việc của mình.
ALTER TABLE agent_outputs ADD COLUMN IF NOT EXISTS approved_ids TEXT[];
