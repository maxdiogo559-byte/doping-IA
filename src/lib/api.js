const API = (import.meta.env.VITE_API_URL || "").replace(/\/+$/, "");
export async function api(path, { body, form, signal } = {}) {
  // Modo gratuito: usa a API clássica pública do Pollinations sem exigir chave do usuário.
  // Esse endpoint é legado, sujeito a limites e mudanças do provedor.
  if (path === "/api/chat" && body?.provider === "pollinations") {
    let response;
    try {
      response = await fetch("https://text.pollinations.ai/v1/chat/completions", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          model: "openai-fast",
          messages: [
            { role: "system", content: body.system || "Você é Doping AI. Responda em português brasileiro." },
            ...(body.messages || []).slice(-24)
          ],
          temperature: 0.7,
          max_tokens: 1400,
          stream: false,
          private: true
        }),
        signal
      });
    } catch (e) {
      if (e.name === "AbortError") throw e;
      throw new Error("Não foi possível conectar à IA gratuita. Verifique sua internet ou tente novamente.");
    }
    const data = await response.json().catch(() => null);
    if (!response.ok) {
      throw new Error(data?.error?.message || data?.error || "A IA gratuita está temporariamente indisponível ou atingiu o limite de uso.");
    }
    const answer = data?.choices?.[0]?.message?.content;
    if (typeof answer !== "string" || !answer.trim()) {
      throw new Error("A IA gratuita não retornou uma resposta válida. Tente novamente.");
    }
    return { answer };
  }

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