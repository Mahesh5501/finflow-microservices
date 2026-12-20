# Chat service

Direct conversations for signed-in FinFlow customers. Port **18087**. Schema `chat`.

A customer opens one conversation with another user, sends a message, and the other person's open socket receives it. History, read position and a 45-second presence flag stay in this service. Message events go to Kafka topic `chat.messages` when `CHAT_KAFKA_ENABLED=true`, keyed by conversation id. Presence uses memory unless `CHAT_PRESENCE=redis`.

| Method | Path | Permission |
|---|---|---|
| POST | `/api/v1/chat/conversations` | `chat:write` |
| GET | `/api/v1/chat/conversations` | `chat:read` |
| POST | `/api/v1/chat/conversations/{id}/messages` | `chat:write` |
| GET | `/api/v1/chat/conversations/{id}/messages` | `chat:read` |
| POST | `/api/v1/chat/conversations/{id}/read` | `chat:write` |
| GET | `/api/v1/chat/presence?userIds=` | `chat:read` |
| WebSocket | `/ws/chat` | `chat:write` |

The same `clientMessageId` from one sender stores one message. Someone who is not in the conversation gets 404.
