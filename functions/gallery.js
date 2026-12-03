/**
 * Phone gallery tools for the Crewsync connector: see the photos on Dan's phone (with small previews) and put the
 * ones he wants into a project's daily log, the same way the Daily Log screen's photo button does.
 *
 * How it works (the same request/answer pattern as phone.js):
 *   phone_list_photos      -> commands/{id} kind "listPhotos" {from, to, limit}. Sierra Link (phone) reads the
 *                             gallery and writes /sierra/{uid}/photos/{mediaId}: name, takenAt, size, width,
 *                             height, thumb (small JPEG, base64). Its result is JSON {ids, total}.
 *   phone_add_photos_to_log -> commands/{id} kind "uploadPhotos" {ids, projectId, date}. The phone uploads each
 *                             full-size photo to Storage at projects/{projectId}/daily_logs/{date}/{name} (as the
 *                             app does) and its result is JSON {uploaded: [{id, name, url}], failed: [...]}.
 *                             The project check happens here, and a server-only note (photoFilings/{commandId},
 *                             which no phone can write) says where the photos go. When the phone marks the command
 *                             done, fileUploadedPhotos (a Firestore trigger) adds them to the log and to the
 *                             project's Files under Photos > date, so it finishes even after this tool returns.
 */

const { onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { getFirestore } = require("firebase-admin/firestore");
const { logger } = require("firebase-functions");
const dailyReport = require("./dailyReport");

const MAX_LIST = 30;

function registerGalleryTools({ reg, ctx, z, json, ToolError, findProject, resolveLogDate, parseDate, fmtDateTime }) {
  const space = () => {
    if (!ctx.uid) throw new ToolError("This account has no user id, so it has no phone space.");
    return ctx.db.collection("sierra").doc(ctx.uid);
  };

  /** Puts a request on the phone's list and waits for it (the phone checks every 20 s when Claude access is on). */
  async function command(fields, wait) {
    const ref = space().collection("commands").doc();
    await ref.set({ ...fields, from: "claude", at: Date.now(), done: false });
    const until = Date.now() + wait;
    while (Date.now() < until) {
      await new Promise((r) => setTimeout(r, 2500));
      const d = (await ref.get()).data() || {};
      if (d.done) return { id: ref.id, done: true, result: d.result || "" };
    }
    return { id: ref.id, done: false };
  }

  const parseResult = (r) => { try { return JSON.parse(r); } catch (_) { return null; } };

  reg("phone_list_photos",
    "Photos on Dan's phone taken in a time window, newest first, with a small preview of each so you can see what they are " +
    "(names alone are just dates). For 'photos from today' use from 'today'; for 'this morning' use from today's date at 00:00 " +
    "and to 12:00 local. Pick the job photos (leave out receipts, screenshots and personal pictures) and pass their ids to " +
    "phone_add_photos_to_log. Needs \"Let Claude see my photos\" turned on in Sierra Link.",
    {
      from: z.string().optional().describe("Start: 'today', 'yesterday', YYYY-MM-DD or YYYY-MM-DDTHH:MM (local time). Default today"),
      to: z.string().optional().describe("End, same forms. Default now"),
      limit: z.number().int().min(1).max(MAX_LIST).optional().describe(`At most this many (newest first), default 20, max ${MAX_LIST}`),
    },
    async (a) => {
      const from = parseDate(a.from || "today", ctx.tz);
      const to = a.to ? parseDate(a.to, ctx.tz, { endOfDay: true }) : Date.now();
      if (!(from < to)) throw new ToolError("The window is empty: 'from' must be before 'to'.");
      const cmd = await command({ kind: "listPhotos", from, to, limit: a.limit || 20 }, 50000);
      if (!cmd.done) {
        return json({ requestId: cmd.id, note: "The phone hasn't answered yet (it may be off, asleep or out of signal, or Claude photo access is off in Sierra Link). Try again in a minute." });
      }
      const r = parseResult(cmd.result);
      if (!r) throw new ToolError(`The phone said: ${cmd.result}`);
      const window = `${fmtDateTime(from, ctx.tz)} to ${fmtDateTime(to, ctx.tz)}`;
      if (!r.ids || !r.ids.length) return json({ window, count: 0, note: "No photos on the phone in that window." });
      const docs = await Promise.all(r.ids.map((id) => space().collection("photos").doc(String(id)).get()));
      const content = [{ type: "text", text: JSON.stringify({ window, count: r.ids.length, totalInWindow: r.total, note: r.total > r.ids.length ? `Showing the newest ${r.ids.length} of ${r.total}; narrow the window for the rest.` : undefined }, null, 2) }];
      docs.forEach((d, i) => {
        if (!d.exists) return;
        const p = d.data();
        content.push({ type: "text", text: `Photo ${i + 1}: id ${d.id} - ${p.name} - taken ${fmtDateTime(p.takenAt, ctx.tz)}${p.size ? ` - ${(p.size / 1048576).toFixed(1)} MB` : ""}` });
        if (p.thumb) content.push({ type: "image", data: p.thumb, mimeType: "image/jpeg" });
      });
      return { content };
    });

  reg("phone_add_photos_to_log",
    "Upload photos from Dan's phone (ids from phone_list_photos) into a project's daily log for a day, the same as the Daily " +
    "Log's photo button: they show in the log, its PDF and the weekly report, and in the project's Files under Photos > date. " +
    "Full-size uploads can take a minute or two over cell; they're added to the log by themselves when the phone finishes.",
    {
      project: z.string().describe("Project name or ID"),
      date: z.string().optional().describe("The log's day: YYYY-MM-DD, 'today' (default) or 'yesterday'"),
      photoIds: z.array(z.string()).min(1).max(MAX_LIST),
    },
    async (a) => {
      const p = await findProject(ctx, a.project);
      const date = resolveLogDate(a.date);
      const ref = space().collection("commands").doc();
      // Where these go, written by the server only (photoFilings has no client access in firestore.rules)
      await ctx.db.collection("photoFilings").doc(ref.id).set({
        uid: ctx.uid, projectId: p.id, projectName: p.name, date, by: ctx.email || "", at: Date.now(), filed: false,
      });
      await ref.set({ kind: "uploadPhotos", ids: a.photoIds.join(" | "), projectId: p.id, date, from: "claude", at: Date.now(), done: false });
      const until = Date.now() + 50000;
      while (Date.now() < until) {
        await new Promise((r) => setTimeout(r, 2500));
        const f = (await ctx.db.collection("photoFilings").doc(ref.id).get()).data() || {};
        if (f.filed) return json({ project: p.name, date, added: f.added || [], failed: f.failed || undefined, note: f.note || undefined });
      }
      return json({
        project: p.name, date, requestId: ref.id, photos: a.photoIds.length,
        note: "The phone is still uploading (full-size photos over cell take a while). They'll be added to the log by themselves when it finishes; get_daily_log shows them once they're in.",
      });
    });
}

/** Photos > {date} in the project's Files (made if missing), as the app's PhotoFolders.kt does. */
async function photoFolderId(db, projectId, date) {
  const coll = db.collection("projects").doc(projectId).collection("folders");
  const folders = (await coll.get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const same = (a, b) => String(a || "").trim().toLowerCase() === String(b || "").trim().toLowerCase();
  const now = Date.now();
  let photosId = (folders.find((f) => !f.parentFolderId && same(f.name, "Photos")) || folders.find((f) => f.id === "photos") || {}).id;
  if (!photosId) { photosId = "photos"; await coll.doc(photosId).set({ projectId, name: "Photos", createdAt: now }); }
  const dayId = `photos_${date}`;
  let id = (folders.find((f) => f.parentFolderId === photosId && same(f.name, date)) || folders.find((f) => f.id === dayId) || {}).id;
  if (!id) { id = dayId; await coll.doc(id).set({ projectId, name: date, parentFolderId: photosId, createdAt: now }); }
  return id;
}

/** When the phone finishes an upload request: add the photos to the daily log and the project's Photos folder. */
const fileUploadedPhotos = onDocumentUpdated("sierra/{uid}/commands/{commandId}", async (event) => {
  const after = event.data?.after?.data();
  const before = event.data?.before?.data();
  if (!after || after.kind !== "uploadPhotos" || !after.done || before?.done) return;
  const db = getFirestore();
  const filingRef = db.collection("photoFilings").doc(event.params.commandId);
  const filing = (await filingRef.get()).data();
  // Only requests the connector made (and checked) are filed; a request written straight to the phone space is ignored
  if (!filing || filing.filed || filing.uid !== event.params.uid) return;
  let r = null;
  try { r = JSON.parse(after.result || ""); } catch (_) { /* not JSON: the phone reported a problem */ }
  if (!r || !Array.isArray(r.uploaded)) {
    await filingRef.update({ filed: true, added: [], note: `The phone couldn't upload them: ${after.result || "no answer"}` });
    return;
  }
  const { projectId, date, by } = filing;
  const now = Date.now();
  const files = r.uploaded.filter((u) => u && u.url && u.name).map((u, i) => ({
    id: `dl_${now + i}`, name: u.name, url: u.url, uploadedBy: by, uploadedAt: now + i,
  }));
  const logRef = db.collection("projects").doc(projectId).collection("dailyLogs").doc(date);
  const added = await db.runTransaction(async (tx) => {
    const snap = await tx.get(logRef);
    const log = dailyReport.normalizeLog(projectId, date, snap.exists ? snap.data() : {});
    const have = new Set(log.photos.map((p) => p && p.url));
    const fresh = files.filter((f) => !have.has(f.url));
    if (!fresh.length) return [];
    const update = { photos: [...log.photos, ...fresh], updatedBy: by, updatedAt: now };
    if (by && !log.contributors.includes(by)) update.contributors = [...log.contributors, by];
    if (!log.createdBy) { update.createdBy = by; update.createdAt = now; }
    tx.set(logRef, update, { merge: true });
    return fresh;
  });
  if (added.length) {
    try {
      const folderId = await photoFolderId(db, projectId, date);
      const filesColl = db.collection("projects").doc(projectId).collection("files");
      for (const f of added) await filesColl.add({ ...f, id: "", folderId });
    } catch (e) { logger.warn("Photos folder copy failed", e); }
  }
  await filingRef.update({ filed: true, filedAt: Date.now(), added: added.map((f) => f.name), failed: r.failed && r.failed.length ? r.failed : null });
  logger.info(`Filed ${added.length} phone photo(s) to ${filing.projectName} ${date}`);
});

module.exports = { registerGalleryTools, fileUploadedPhotos, photoFolderId };
