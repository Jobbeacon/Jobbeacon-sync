# JobBeacon sync

Service riêng đồng bộ tin tuyển dụng từ Postgres sang index Elasticsearch `jobs`. Nó đọc WAL của `job_search_outbox` bằng Debezium. API `Jobbeacon-be` không nhúng phần này.

`searchJobs` đọc index này. Chi tiết job vẫn đọc Postgres.

## Chạy

Postgres của JobBeacon phải bật `wal_level=logical`. Compose trong `infras-deployment` tạo database đó ở cổng `5433`.

```bash
cd ../infras-deployment
docker compose up -d jobbeacon-db elasticsearch
```

Chạy API trước để Liquibase tạo `job_search_outbox`, rồi chạy sync:

```bash
DB_URL=jdbc:postgresql://localhost:5433/job_platform \
DB_USERNAME=postgres \
DB_PASSWORD=postgres \
ELASTICSEARCH_URL=http://localhost:9200 \
mvn spring-boot:run
```

Health: `http://localhost:8081/health`.

Job đã có trong database được đổ vào outbox bằng cách chạy API một lần với `SEARCH_BACKFILL_ON_STARTUP=true`.

## Chế độ chạy

Property `sync.mode` (env `SYNC_MODE`) chọn runner:

| Giá trị | Runner | Việc làm |
|---|---|---|
| `stream` (mặc định, cả khi không đặt) | `DebeziumEngineRunner` | Đọc WAL của `job_search_outbox`, ghi liên tục vào alias `jobs`. |
| `rebuild` | `JobIndexRebuildRunner` | Tạo index mới `jobs-<yyyyMMddHHmmss>` với mapping hiện tại, đổ bản mới nhất của mỗi job trong outbox, chuyển alias `jobs` sang index mới, xoá index cũ, rồi thoát. |

Dựng lại index từ các hàng outbox còn lại, rồi đổi alias `jobs`:

```bash
SYNC_MODE=rebuild mvn spring-boot:run
```

Sau khi rebuild xong, chạy lại với `SYNC_MODE=stream` (hoặc bỏ biến) để tiếp tục đồng bộ.

## Mapping index

Mapping nằm ở `JobsIndex`. Các field phục vụ gợi ý khi gõ:

- `title`: text `vi_text`, sub-field `title.keyword` (keyword, `ignore_above` 256) và `title.suggest` (`search_as_you_type`, analyzer `vi_text`).
- `title_key`: keyword, do API sinh (`JobTitleNormalizer.normalize(title)`) trong payload outbox.
- `company_name`: text `vi_text`, sub-field `company_name.keyword` và `company_name.suggest` (`search_as_you_type`, `vi_text`).

Đổi mapping chỉ áp dụng cho index tạo mới, nên phải rebuild index.

## Thứ tự deploy khi đổi mapping

1. Deploy sync bản mới.
2. Deploy API, chạy một lần với `SEARCH_BACKFILL_ON_STARTUP=true` để outbox có payload mới (gồm `title_key`).
3. Chạy sync với `SYNC_MODE=rebuild`.
4. Chạy lại sync với `SYNC_MODE=stream`.
5. Deploy FE.

Chỉ chạy một instance. Một replication slot `jobbeacon_search` chỉ có một consumer.
