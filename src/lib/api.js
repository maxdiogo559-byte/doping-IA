const API = (import.meta.env.VITE_API_URL || "https://doping-ai-maxdiogo559.onrender.com").replace(/\/+$/, "");
export async function api(path, { body, form, signal } = {}) {
  let response;
  try {
    response = await fetch(`${API}${path}`, {
      method: body || form ? "POST" : "GET",
      headers: body ? { "Content-Type": "application/json" } : undefined,
      body: form || (body ? JSON.stringify(body) : undefined),
      signal
    });
  } catch (e) {
    if (e.name === "AbortError") throw e;
    throw new Error("Não foi possível falar com o servidor. Verifique sua internet.");
  }
  const data = await response.json().catch(() => null);
  if (!response.ok || !data) throw new Error(data?.error || `Erro do servidor (${response.status}).`);
  return data;
}
