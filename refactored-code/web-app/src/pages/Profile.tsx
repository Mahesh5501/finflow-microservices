import { FormEvent, useEffect, useState } from "react";
import { api, currentSession, refreshSession } from "../api";
import { Card, Field, Loading, Select, useAction, useLoad, when } from "../ui";

type Profile = {
  fullName?: string;
  dateOfBirth?: string;
  phone?: string;
  status?: string;
  kycStatus?: string;
  address?: { line1?: string; city?: string; state?: string; postalCode?: string; country?: string };
};
type Kyc = { submissionId: number; status: string; documentType: string; documentNumberMasked?: string; submittedAt?: string; rejectionReason?: string; documents?: unknown[] };

export default function Profile() {
  const s = currentSession()!;
  const profile = useLoad(() => api<Profile>("/api/v1/customers/me"));
  const kyc = useLoad(() => api<Kyc[]>("/api/v1/customers/me/kyc").catch(() => [] as Kyc[]));

  const [fullName, setFullName] = useState("");
  const [dob, setDob] = useState("1990-01-15");
  const [phone, setPhone] = useState("+919876543210");
  const [line1, setLine1] = useState("12 MG Road");
  const [city, setCity] = useState("Bengaluru");
  const [state, setState] = useState("KA");
  const [postalCode, setPostalCode] = useState("560001");
  const [docType, setDocType] = useState("PAN");
  const [docNumber, setDocNumber] = useState("ABCDE1234F");
  const save = useAction();
  const submitKyc = useAction();

  useEffect(() => {
    const p = profile.data;
    if (!p) return;
    if (p.fullName) setFullName(p.fullName);
    if (p.dateOfBirth) setDob(p.dateOfBirth);
    if (p.phone) setPhone(p.phone);
    if (p.address?.line1) setLine1(p.address.line1);
    if (p.address?.city) setCity(p.address.city);
    if (p.address?.state) setState(p.address.state);
    if (p.address?.postalCode) setPostalCode(p.address.postalCode);
  }, [profile.data]);

  const onSave = (e: FormEvent) => {
    e.preventDefault();
    save.run(async () => {
      await api("/api/v1/customers/me", {
        method: "PUT",
        body: { fullName, dateOfBirth: dob, phone, address: { line1, city, state, postalCode, country: "IN" } },
      });
      await profile.reload();
    }, "Profile saved");
  };

  const onKyc = (e: FormEvent) => {
    e.preventDefault();
    submitKyc.run(async () => {
      await api("/api/v1/customers/me/kyc", { body: { documentType: docType, documentNumber: docNumber } });
      await Promise.all([kyc.reload(), profile.reload()]);
    }, "KYC submitted for review");
  };

  const latest = [...(kyc.data ?? [])].sort((a, b) => b.submissionId - a.submissionId)[0];

  const upload = useAction();
  const [file, setFile] = useState<File>();
  const onUpload = (e: FormEvent) => {
    e.preventDefault();
    upload.run(async () => {
      if (!latest || !file) throw new Error("Choose a PDF, JPEG or PNG first");
      const form = new FormData();
      form.append("file", file);
      await api(`/api/v1/customers/me/kyc/${latest.submissionId}/documents`, { form });
      await kyc.reload();
    }, "Document uploaded");
  };

  return (
    <>
      <Card
        title="Status"
        actions={
          <button className="secondary" onClick={async () => { await refreshSession(); await profile.reload(); }}>
            Reload status
          </button>
        }
      >
        <Loading {...profile} />
        <div className="row">
          <span>User ID: <b data-testid="my-user-id">{s.userId}</b></span>
          <span className="badge">Customer: {profile.data?.status ?? "-"}</span>
          <span className="badge" data-testid="kyc-status">KYC: {profile.data?.kycStatus ?? "-"}</span>
          <span className="badge">Session: {s.customerStatus ?? "-"}</span>
        </div>
        <p className="muted small">After staff approve your KYC, use "Refresh session" so the new status reaches every service.</p>
      </Card>
      <div className="grid">
        <Card title="Personal details">
          <form onSubmit={onSave}>
            <Field label="Full name" value={fullName} onChange={setFullName} />
            <Field label="Date of birth" type="date" value={dob} onChange={setDob} />
            <Field label="Phone" value={phone} onChange={setPhone} />
            <Field label="Address line 1" value={line1} onChange={setLine1} />
            <Field label="City" value={city} onChange={setCity} />
            <Field label="State" value={state} onChange={setState} />
            <Field label="Postal code" value={postalCode} onChange={setPostalCode} />
            <button disabled={save.busy}>Save profile</button>
          </form>
          {save.notice}
        </Card>
        <Card title="KYC">
          <form onSubmit={onKyc}>
            <Select label="Document type" value={docType} onChange={setDocType} options={["PAN", "AADHAAR", "PASSPORT", "DRIVING_LICENCE"]} />
            <Field label="Document number" value={docNumber} onChange={setDocNumber} />
            <button disabled={submitKyc.busy}>Submit KYC</button>
          </form>
          {submitKyc.notice}
          {latest && (
            <p className="small">
              Latest submission #{latest.submissionId}: <b>{latest.status}</b> ({latest.documentType} {latest.documentNumberMasked}) · {when(latest.submittedAt)}
              {latest.rejectionReason && <> · {latest.rejectionReason}</>}
              {" · "}<span data-testid="kyc-documents">{latest.documents?.length ?? 0} document(s)</span>
            </p>
          )}
          {latest?.status === "SUBMITTED" && (
            <form onSubmit={onUpload}>
              <label>
                Document scan (PDF, JPEG or PNG, up to 5 MB). Staff need one before approving.
                <input type="file" accept="application/pdf,image/jpeg,image/png" aria-label="Document scan" onChange={(e) => setFile(e.target.files?.[0])} />
              </label>
              <button disabled={upload.busy}>Upload document</button>
            </form>
          )}
          {upload.notice}
        </Card>
      </div>
    </>
  );
}
