import { FormEvent, useEffect, useState } from "react";
import { api } from "../api";
import { Card, Field, Loading, useAction, useLoad } from "../ui";

type Video = { videoId: number; ownerUserId: number; title: string; description?: string; status: string; viewCount: number };

export default function Videos() {
  const [q, setQ] = useState("");
  const [query, setQuery] = useState("");
  const catalogue = useLoad(() => api<Video[]>(`/api/v1/videos${query ? `?q=${encodeURIComponent(query)}` : ""}`), [query]);
  const mine = useLoad(() => api<Video[]>("/api/v1/videos/mine"));
  const [playing, setPlaying] = useState<{ video: Video; url: string; views?: string }>();

  useEffect(() => () => { if (playing) URL.revokeObjectURL(playing.url); }, [playing]);

  const [title, setTitle] = useState("");
  const [file, setFile] = useState<File>();
  const upload = useAction();
  const onUpload = (e: FormEvent) => {
    e.preventDefault();
    upload.run(async () => {
      if (!file) throw new Error("Choose a video file");
      const form = new FormData();
      form.append("title", title);
      form.append("file", file);
      await api("/api/v1/videos", { form });
      setTitle("");
      await mine.reload();
    }, "Uploaded as draft");
  };

  const publish = useAction();
  const onPublish = (v: Video) =>
    publish.run(async () => {
      await api(`/api/v1/videos/${v.videoId}/publish`, { method: "POST" });
      await Promise.all([mine.reload(), catalogue.reload()]);
    }, `"${v.title}" is live`);

  const play = useAction();
  // <video src> cannot send the Authorization header, so the clip is fetched as a blob.
  const onPlay = (v: Video) =>
    play.run(async () => {
      const res = await api<Response>(`/api/v1/videos/${v.videoId}/playback`, { raw: true });
      const blob = await res.blob();
      setPlaying({ video: v, url: URL.createObjectURL(blob), views: res.headers.get("X-View-Count") ?? undefined });
      await catalogue.reload();
    }, `Playing "${v.title}"`);

  return (
    <>
      {playing && (
        <Card title={`Now playing: ${playing.video.title}`} actions={<button className="secondary" onClick={() => setPlaying(undefined)}>Close</button>}>
          <video src={playing.url} controls autoPlay muted data-testid="player" />
          {playing.views && <p className="small" data-testid="view-count">{playing.views} views</p>}
        </Card>
      )}
      <div className="grid">
        <Card title="Upload a video">
          <form onSubmit={onUpload}>
            <Field label="Title" value={title} onChange={setTitle} />
            <label>
              Video file (up to 20 MB)
              <input type="file" accept="video/*" aria-label="Video file" onChange={(e) => setFile(e.target.files?.[0])} />
            </label>
            <button disabled={upload.busy}>Upload</button>
          </form>
          {upload.notice}
        </Card>
        <Card title="My videos" actions={<button className="secondary" onClick={mine.reload}>Reload</button>}>
          <Loading {...mine} />
          {publish.notice}
          {(mine.data ?? []).map((v) => (
            <div key={v.videoId} className="row">
              <span>{v.title}</span>
              <span className="badge">{v.status}</span>
              {v.status !== "published" && <button onClick={() => onPublish(v)}>Publish</button>}
            </div>
          ))}
          {mine.data?.length === 0 && <p className="muted">No uploads yet.</p>}
        </Card>
      </div>
      <Card title="Watch">
        <form className="inline" onSubmit={(e) => { e.preventDefault(); setQuery(q.trim()); }}>
          <Field label="Search videos" value={q} onChange={setQ} required={false} />
          <button>Search</button>
        </form>
        <Loading {...catalogue} />
        {play.notice?.props.ok === false && play.notice}
        <table>
          <tbody>
            {(catalogue.data ?? []).map((v) => (
              <tr key={v.videoId}>
                <td>{v.title}</td>
                <td className="muted">by user #{v.ownerUserId}</td>
                <td>{v.viewCount} views</td>
                <td><button onClick={() => onPlay(v)}>Play</button></td>
              </tr>
            ))}
          </tbody>
        </table>
        {catalogue.data?.length === 0 && <p className="muted">No published videos.</p>}
      </Card>
    </>
  );
}
