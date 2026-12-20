import { useEffect, useMemo, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { Icon, IconName } from "./icons";
import { actions, allItems } from "./nav";

type Entry = { label: string; hint: string; to: string; icon: IconName };

export default function Palette({ open, onClose, staff }: { open: boolean; onClose: () => void; staff: boolean }) {
  const navigate = useNavigate();
  const [query, setQuery] = useState("");
  const [index, setIndex] = useState(0);
  const input = useRef<HTMLInputElement>(null);

  const entries = useMemo<Entry[]>(() => {
    const pages = allItems
      .filter((i) => staff || !i.staff)
      .map((i) => ({ label: i.label, hint: "Page", to: i.to, icon: i.icon }));
    const all = [...pages, ...actions.map((a) => ({ ...a, hint: "Action" }))];
    const q = query.trim().toLowerCase();
    return q ? all.filter((e) => e.label.toLowerCase().includes(q)) : all;
  }, [query, staff]);

  useEffect(() => {
    if (open) {
      setQuery("");
      setIndex(0);
      setTimeout(() => input.current?.focus(), 0);
    }
  }, [open]);

  if (!open) return null;

  const go = (e?: Entry) => {
    if (!e) return;
    navigate(e.to);
    onClose();
  };

  return (
    <div className="palette-backdrop" onClick={onClose}>
      <div className="palette" role="dialog" aria-label="Jump to" onClick={(e) => e.stopPropagation()}>
        <div className="palette-search">
          <Icon name="search" />
          <input
            ref={input}
            value={query}
            placeholder="Jump to a page or action…"
            aria-label="Jump to"
            onChange={(e) => {
              setQuery(e.target.value);
              setIndex(0);
            }}
            onKeyDown={(e) => {
              if (e.key === "ArrowDown") {
                e.preventDefault();
                setIndex((i) => Math.min(i + 1, entries.length - 1));
              } else if (e.key === "ArrowUp") {
                e.preventDefault();
                setIndex((i) => Math.max(i - 1, 0));
              } else if (e.key === "Enter") {
                go(entries[index]);
              } else if (e.key === "Escape") {
                onClose();
              }
            }}
          />
          <kbd>Esc</kbd>
        </div>
        <ul>
          {entries.map((e, i) => (
            <li key={`${e.hint}-${e.label}`}>
              <button className={i === index ? "palette-item active" : "palette-item"} onMouseEnter={() => setIndex(i)} onClick={() => go(e)}>
                <Icon name={e.icon} />
                <span>{e.label}</span>
                <small>{e.hint}</small>
              </button>
            </li>
          ))}
          {entries.length === 0 && <li className="muted palette-empty">Nothing matches “{query}”.</li>}
        </ul>
      </div>
    </div>
  );
}
