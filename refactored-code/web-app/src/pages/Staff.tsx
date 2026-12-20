import { api, Page } from "../api";
import { Card, Loading, useAction, useLoad, when } from "../ui";

type Review = { submissionId: number; userId: number; documentType: string; documentNumberMasked: string; status: string; submittedAt: string; documents?: unknown[] };

export default function Staff() {
  const queue = useLoad(() => api<Page<Review>>("/api/v1/kyc/reviews?limit=50"));
  const { run, notice } = useAction();

  const decide = (r: Review, approve: boolean) =>
    run(async () => {
      if (approve) await api(`/api/v1/kyc/reviews/${r.submissionId}/approve`, { method: "POST" });
      else await api(`/api/v1/kyc/reviews/${r.submissionId}/reject`, { body: { reason: "Document could not be verified" } });
      await queue.reload();
    }, `${approve ? "Approved" : "Rejected"} KYC for user #${r.userId}`);

  return (
    <Card title="KYC review queue" actions={<button className="secondary" onClick={queue.reload}>Reload</button>}>
      <Loading {...queue} />
      {notice}
      {queue.data && queue.data.items.length === 0 && <p className="muted">Nothing waiting for review.</p>}
      {!!queue.data?.items.length && (
        <table>
          <thead>
            <tr><th>Submission</th><th>User</th><th>Document</th><th>Submitted</th><th></th></tr>
          </thead>
          <tbody>
            {queue.data.items.map((r) => (
              <tr key={r.submissionId} data-testid={`kyc-user-${r.userId}`}>
                <td>#{r.submissionId}</td>
                <td>#{r.userId}</td>
                <td>{r.documentType} {r.documentNumberMasked} · {r.documents?.length ?? 0} file(s)</td>
                <td>{when(r.submittedAt)}</td>
                <td className="row">
                  <button onClick={() => decide(r, true)}>Approve</button>
                  <button className="secondary" onClick={() => decide(r, false)}>Reject</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Card>
  );
}
