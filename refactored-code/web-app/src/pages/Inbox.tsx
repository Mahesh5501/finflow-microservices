import { api, Page } from "../api";
import { Card, Loading, useAction, useLoad, when } from "../ui";

type Notification = { id: number; eventType: string; category: string; subject: string; body: string; unread: boolean; createdAt: string };

export default function Inbox() {
  const list = useLoad(() => api<Page<Notification>>("/api/v1/notifications?limit=50"));
  const { run, notice } = useAction();

  return (
    <Card
      title="Inbox"
      actions={
        <div className="row">
          <button className="secondary" onClick={list.reload}>Reload</button>
          <button onClick={() => run(async () => { await api("/api/v1/notifications/read-all", { method: "POST" }); await list.reload(); }, "All marked as read")}>
            Mark all read
          </button>
        </div>
      }
    >
      <Loading {...list} />
      {notice}
      {list.data?.items.length === 0 && <p className="muted">No notifications yet.</p>}
      <table>
        <tbody>
          {(list.data?.items ?? []).map((n) => (
            <tr key={n.id} data-testid="notification" style={{ fontWeight: n.unread ? 600 : 400 }}>
              <td>{when(n.createdAt)}</td>
              <td><span className="badge">{n.category}</span></td>
              <td data-testid="notification-subject">{n.subject}</td>
              <td className="muted">{n.body}</td>
              <td>
                {n.unread && (
                  <button className="secondary" onClick={() => run(async () => { await api(`/api/v1/notifications/${n.id}/read`, { method: "POST" }); await list.reload(); }, "Marked as read")}>
                    Mark read
                  </button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}
