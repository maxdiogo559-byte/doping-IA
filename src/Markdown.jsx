import React from "react";
const INLINE = /(`[^`\n]+`|\*\*[^\n]+?\*\*|\*[^*\s](?:[^*\n]*[^*\s])?\*)/g;
function inline(text) {
  return text.split(INLINE).map((part, i) => {
    if (i % 2 === 0) return part;
    if (part.startsWith("`")) return <code key={i}>{part.slice(1,-1)}</code>;
    if (part.startsWith("**")) return <strong key={i}>{inline(part.slice(2,-2))}</strong>;
    return <em key={i}>{part.slice(1,-1)}</em>;
  });
}
export default function Markdown({text}) {
  return <div className="markdown">{String(text).split("\n").map((line,i)=>line.trim()?<p key={i}>{inline(line)}</p>:null)}</div>;
}