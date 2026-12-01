# Sinh từ đồng nghĩa nghề nghiệp Việt–Anh

Kết quả: `src/main/resources/search/synonyms_vi_en.txt` (Solr format, đã fold, mỗi dòng `a, b, c # <id>`,
id = QID Wikidata hoặc `override-<slug>`). Sync nạp file này vào synonyms set `jobs-synonyms` của ES.
File kết quả được sinh tự động — không sửa tay.

## Nguồn
- **Wikidata** (CC0 1.0): item occupation (Q12737077), profession (Q28640) và mọi item có mã ISCO-08 (P952),
  có nhãn tiếng Việt; lấy label + altLabel vi/en. Nhóm theo QID. Snapshot raw: `data/wikidata_occupations.json`
  (ngày ghi trong `_snapshot_date`, hiện tại 2026-11-30).
- **`synonyms_override.txt`**: ≤ 20 dòng bổ sung thủ công cho cách gọi phổ biến trong tin tuyển dụng mà Wikidata
  không có (kinh doanh↔sales, kế toán↔accountant, nhân sự↔hr...). Mỗi dòng có comment số job thật mỗi vế.

## Lọc
fold (NFD bỏ dấu, đ→d, lowercase, ký tự lạ → space); bỏ từ chung/đa nghĩa (`GENERIC_TERMS`, `STOP_TERMS`),
QID không liên quan tuyển dụng (`STOP_QIDS`, rà tay), cụm > 4 từ. altLabel chỉ giữ khi có trong job thật và
(nhiều từ hoặc có trong title). Nhóm giữ khi còn ≥ 2 cách gọi và ≥ 1 cách gọi có trong title job. Nhóm là tập con
của nhóm khác bị bỏ. Đếm job: `_count` match_phrase title/description trên ES (chỉ đọc).

## Chạy
```bash
# tải lại Wikidata (3 truy vấn, nghỉ 65s giữa các lần vì WDQS giới hạn tốc độ) + đếm trên ES local
python3 -I scripts/synonyms/build_synonyms.py --es http://localhost:9200 --index jobs
# chạy lại offline từ snapshot (vẫn cần ES để đếm)
python3 -I scripts/synonyms/build_synonyms.py --offline [--report /đường/dẫn/thống_kê.json]
```
Sau khi chạy, rà dòng mới trong file kết quả; nhóm sai nghĩa thì thêm QID vào `STOP_QIDS` hoặc từ vào `STOP_TERMS`.
