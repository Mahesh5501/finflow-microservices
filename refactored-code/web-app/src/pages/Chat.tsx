import { FormEvent, useEffect, useRef, useState } from "react";
import { api, currentSession } from "../api";
import { Card, Field, Loading, useAction, useLoad, when } from "../ui";

type Conversation = { conversationId: number; peerUserId: number; updatedAt: string };
type Message = { messageId: number; conversationId: number; senderUserId: number; body: string; createdAt: string };

/** One socket per page: chat-service pushes {type:"message", ...} for every conversation the user is in. */
function useChatSocket(onMessage: (m: Message) => void) {
  const [live, setLive] = useState(false);
  const handler = useRef(onMessage);
  handler.current = onMessage;
  useEffect(() => {
    let socket: WebSocket | undefined;
    let closed = false;
    let ping: ReturnType<typeof setInterval> | undefined;
    const connect = () => {
      const token = currentSession()?.accessToken;
      if (!token || closed) return;
      const scheme = location.protocol === "https:" ? "wss" : "ws";
      socket = new WebSocket(`${scheme}://${location.host}/ws/chat?access_token=${encodeURIComponent(token)}`);
      socket.onopen = () => {
        setLive(true);
        ping = setInterval(() => socket?.readyState === WebSocket.OPEN && socket.send("ping"), 25000);
      };
      socket.onmessage = (e) => {
        if (e.data === "pong") return;
        try {
          const data = JSON.parse(e.data);
          if (data.type === "message") handler.current(data as Message);
        } catch {
          /* ignore non-JSON frames */
        }
      };
      socket.onclose = () => {
        setLive(false);
        clearInterval(ping);
        if (!closed) setTimeout(connect, 3000);
      };
    };
    connect();
    return () => {
      closed = true;
      clearInterval(ping);
      socket?.close();
    };
  }, []);
  return live;
}

export default function Chat() {
  const me = currentSession()!.userId;
  const conversations = useLoad(() => api<Conversation[]>("/api/v1/chat/conversations"));
  const [activeId, setActiveId] = useState<number>();
  const [messages, setMessages] = useState<Message[]>([]);
  const [peer, setPeer] = useState("");
  const [text, setText] = useState("");
  const start = useAction();
  const send = useAction();

  const active = conversations.data?.find((c) => c.conversationId === activeId) ?? conversations.data?.[0];

  const live = useChatSocket((m) => {
    if (m.conversationId === active?.conversationId) {
      setMessages((list) => (list.some((x) => x.messageId === m.messageId) ? list : [...list, m]));
    } else {
      conversations.reload();
    }
  });

  useEffect(() => {
    if (!active) return;
    let stop = false;
    const load = () =>
      api<Message[]>(`/api/v1/chat/conversations/${active.conversationId}/messages`).then((list) => {
        if (stop) return;
        setMessages(list);
        const last = list[list.length - 1];
        if (last) api(`/api/v1/chat/conversations/${active.conversationId}/read`, { body: { messageId: last.messageId } }).catch(() => undefined);
      });
    load();
    // Polling backs up the socket if it drops.
    const timer = setInterval(load, live ? 15000 : 3000);
    return () => {
      stop = true;
      clearInterval(timer);
    };
  }, [active?.conversationId, live]);

  const onStart = (e: FormEvent) => {
    e.preventDefault();
    start.run(async () => {
      const c = await api<Conversation>("/api/v1/chat/conversations", { body: { peerUserId: Number(peer) } });
      await conversations.reload();
      setActiveId(c.conversationId);
    }, "Conversation ready");
  };

  const onSend = (e: FormEvent) => {
    e.preventDefault();
    if (!active || !text.trim()) return;
    send.run(async () => {
      const m = await api<Message>(`/api/v1/chat/conversations/${active.conversationId}/messages`, {
        body: { body: text.trim(), clientMessageId: crypto.randomUUID() },
      });
      setMessages((list) => (list.some((x) => x.messageId === m.messageId) ? list : [...list, m]));
      setText("");
    }, "Sent");
  };

  return (
    <div className="grid" style={{ gridTemplateColumns: "280px 1fr" }}>
      <Card title="Conversations">
        <form onSubmit={onStart}>
          <Field label="Peer user ID" value={peer} onChange={setPeer} />
          <button disabled={start.busy}>Start chat</button>
        </form>
        {start.notice}
        <Loading {...conversations} />
        {(conversations.data ?? []).map((c) => (
          <button
            key={c.conversationId}
            className={c.conversationId === active?.conversationId ? "" : "secondary"}
            onClick={() => setActiveId(c.conversationId)}
          >
            User #{c.peerUserId}
          </button>
        ))}
      </Card>
      <Card title={active ? `Chat with user #${active.peerUserId}` : "Chat"} actions={<span className="badge" data-testid="chat-live">{live ? "live" : "offline"}</span>}>
        {!active ? (
          <p className="muted">Start a conversation with another user's ID (shown on their Profile page).</p>
        ) : (
          <>
            <div className="messages" data-testid="messages">
              {messages.map((m) => (
                <div key={m.messageId} className={m.senderUserId === me ? "bubble mine" : "bubble"}>
                  {m.body}
                  <div className="muted small">{when(m.createdAt)}</div>
                </div>
              ))}
            </div>
            <form className="inline" onSubmit={onSend}>
              <Field label="Message" value={text} onChange={setText} />
              <button disabled={send.busy}>Send</button>
            </form>
            {send.notice?.props.ok === false && send.notice}
          </>
        )}
      </Card>
    </div>
  );
}
