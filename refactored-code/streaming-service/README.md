# Streaming service

Video catalogue and playback for signed-in customers. Port **18088**. Metadata lives in schema `stream`. Bytes live on local disk, or in MinIO when `STREAM_STORAGE=minio`.

This is the control plane a Hotstar-style app needs locally: upload a clip, publish it, search the catalogue, and play the bytes back. A public CDN would sit in front of the object store later. Uploads are capped at 20 MB.

| Method | Path | Permission |
|---|---|---|
| POST | `/api/v1/videos` multipart `title`, `description`, `file` | `stream:write` |
| POST | `/api/v1/videos/{id}/publish` | `stream:write` |
| GET | `/api/v1/videos?q=` | `stream:read` |
| GET | `/api/v1/videos/mine` | `stream:read` |
| GET | `/api/v1/videos/{id}` | `stream:read` |
| GET | `/api/v1/videos/{id}/playback` | `stream:read` |

A draft is visible only to its owner. Playback of a published video increments `viewCount` and returns the file. The response header `X-View-Count` is the count after that play.
