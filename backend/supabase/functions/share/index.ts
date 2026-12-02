// Supabase Edge Function: protected share links. UNTESTED SCAFFOLD.
//   POST /share            (auth: user JWT)  { documentId, password?, expiresAt? } -> { url }
//   POST /share/revoke     (auth: user JWT)  { linkId }
//   POST /share/open       (public)          { token, password? } -> { title, pages: [signedUrl] }
// Access rules are enforced here, server-side, with the service role key that never leaves the backend.
// Never log request bodies, passwords, tokens or document contents.
import { createClient } from "jsr:@supabase/supabase-js@2";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const PUBLIC_BASE = Deno.env.get("SCANVIORA_PORTAL_URL") ?? "https://example.invalid";
const admin = createClient(SUPABASE_URL, SERVICE_KEY, { auth: { persistSession: false } });

const enc = new TextEncoder();
const hex = (b: ArrayBuffer) => [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, "0")).join("");
const sha256 = async (s: string) => hex(await crypto.subtle.digest("SHA-256", enc.encode(s)));

async function pbkdf2(password: string, salt: Uint8Array, iterations = 210_000): Promise<string> {
  const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  return hex(await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations }, key, 256));
}
async function hashPassword(pw: string) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  return `pbkdf2$210000$${hex(salt.buffer)}$${await pbkdf2(pw, salt)}`;
}
async function verifyPassword(pw: string, stored: string) {
  const [, it, saltHex, hash] = stored.split("$");
  const salt = new Uint8Array(saltHex.match(/../g)!.map((h) => parseInt(h, 16)));
  const got = await pbkdf2(pw, salt, Number(it));
  // constant-time compare
  let diff = got.length ^ hash.length;
  for (let i = 0; i < Math.min(got.length, hash.length); i++) diff |= got.charCodeAt(i) ^ hash.charCodeAt(i);
  return diff === 0;
}
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });

async function userFrom(req: Request) {
  const jwt = req.headers.get("authorization")?.replace("Bearer ", "");
  if (!jwt) return null;
  const { data } = await admin.auth.getUser(jwt);
  return data.user ?? null;
}

Deno.serve(async (req) => {
  const path = new URL(req.url).pathname.replace(/^.*\/share/, "");
  if (req.method !== "POST") return json({ error: "method" }, 405);
  const body = await req.json().catch(() => ({}));

  if (path === "" || path === "/") {
    const user = await userFrom(req);
    if (!user) return json({ error: "unauthorized" }, 401);
    const { data: doc } = await admin.from("documents").select("id").eq("id", body.documentId).eq("owner_id", user.id).is("deleted_at", null).single();
    if (!doc) return json({ error: "not found" }, 404); // also returned for other users' documents
    const token = hex(crypto.getRandomValues(new Uint8Array(24)).buffer);
    const { error } = await admin.from("share_links").insert({
      owner_id: user.id, document_id: doc.id, token_hash: await sha256(token),
      password_hash: body.password ? await hashPassword(String(body.password)) : null,
      expires_at: body.expiresAt ?? null,
    });
    if (error) return json({ error: "could not create link" }, 500);
    return json({ url: `${PUBLIC_BASE}/s/${token}` });
  }

  if (path === "/revoke") {
    const user = await userFrom(req);
    if (!user) return json({ error: "unauthorized" }, 401);
    await admin.from("share_links").update({ revoked_at: new Date().toISOString() }).eq("id", body.linkId).eq("owner_id", user.id);
    return json({ ok: true });
  }

  if (path === "/open") {
    const { data: link } = await admin.from("share_links").select("*").eq("token_hash", await sha256(String(body.token ?? ""))).single();
    // Same response for unknown, revoked and expired links: no oracle.
    const gone = () => json({ error: "This link is invalid, expired or revoked." }, 404);
    if (!link || link.revoked_at || (link.expires_at && new Date(link.expires_at) < new Date())) return gone();
    if (link.password_hash && !(body.password && await verifyPassword(String(body.password), link.password_hash))) {
      return json({ error: "password required" }, 401);
    }
    const { data: doc } = await admin.from("documents").select("title, deleted_at").eq("id", link.document_id).single();
    if (!doc || doc.deleted_at) return gone();
    const { data: pages } = await admin.from("pages").select("processed_path, position").eq("document_id", link.document_id).order("position");
    const urls = await Promise.all((pages ?? []).map(async (p) =>
      (await admin.storage.from("scans").createSignedUrl(p.processed_path, 300)).data?.signedUrl));
    return json({ title: doc.title, pages: urls });
  }
  return json({ error: "not found" }, 404);
});
