/**
 * Phone bridge tools for the Crewsync connector: Dan's phone contacts, call log and texts, and asking his phone to
 * add a contact, put contacts in a group, or send a text.
 *
 * Where the data is: /sierra/{uid}/... in Firestore - the same private space Sierra Link (the phone app in the
 * AiHeadUnitLauncher project, module companion/) already uses to talk to Sierra in the truck. Only that user can read
 * or write it (firestore.rules), and these tools only ever touch the space of the account the connector acts as.
 *
 *   contacts/{id}   name, phones ("Mobile: 555-1212 | Work: ..."), numbers (digits only, space separated),
 *                   emails, company, title, address, notes, groups (" | " separated), updatedAt
 *   calls/{id}      number, name, type (incoming | outgoing | missed | rejected | blocked | voicemail), at, durationSec
 *   texts/{id}      direction (in | out), name, number, body, at, app, source (sms | notification)
 *   status/index    at, contacts, calls, texts, enabled, googleAccount, days   - written by the phone after each sync
 *   status/phone    at, inTruck                                                  - the phone's heartbeat
 *   commands/{id}   kind, ..., from: "claude", at, done, result                 - the phone checks for these and acts
 *
 * Phone-side commands from Claude: createContact, addToGroup, claudeText (a text Dan must approve on the phone
 * before it is sent). The phone checks for commands every few seconds in the truck and every 20 seconds otherwise.
 */

const MAX_SCAN = 3000;

function registerPhoneTools({ reg, ctx, z, json, text, ToolError, norm, parseDate, fmtDateTime, loadContacts, resolveByName }) {
  const space = () => {
    if (!ctx.uid) throw new ToolError("This account has no user id, so it has no phone space.");
    return ctx.db.collection("sierra").doc(ctx.uid);
  };
  const digits = (s) => String(s ?? "").replace(/\D/g, "");
  const last10 = (s) => digits(s).slice(-10);
  const ago = (ms) => {
    if (!ms) return "never";
    const m = Math.round((Date.now() - ms) / 60000);
    return m < 2 ? "just now" : m < 120 ? `${m} minutes ago` : m < 2880 ? `${Math.round(m / 60)} hours ago` : `${Math.round(m / 1440)} days ago`;
  };

  async function indexStatus() {
    const [idx, phone] = await Promise.all([space().collection("status").doc("index").get(), space().collection("status").doc("phone").get()]);
    return { index: idx.exists ? idx.data() : null, phone: phone.exists ? phone.data() : null };
  }

  async function requireIndex() {
    const { index } = await indexStatus();
    if (!index || index.enabled === false) {
      throw new ToolError("Phone search isn't turned on yet. In Sierra Link on the phone, turn on \"Let Claude search my contacts, calls and texts\" and allow the permissions.");
    }
    return index;
  }

  async function loadPhoneContacts() {
    const snap = await space().collection("contacts").limit(MAX_SCAN).get();
    return snap.docs.map((d) => ({ id: d.id, ...d.data(), name: String(d.data().name ?? "").trim() }));
  }

  const contactOut = (c) => {
    const out = { id: c.id, name: c.name };
    for (const k of ["phones", "emails", "company", "title", "address", "notes", "groups"]) if (c[k]) out[k] = c[k];
    return out;
  };

  /** Contacts whose name, company, number or email matches. */
  function matchContacts(all, q) {
    const n = norm(q);
    const d = digits(q);
    return all.filter((c) =>
      norm(c.name).includes(n) || norm(c.company).includes(n) || norm(c.emails).includes(n) ||
      (d.length >= 4 && String(c.numbers || "").split(" ").some((x) => x.includes(d))));
  }

  /** Name for a number, from the synced phone contacts. */
  function nameFor(all, number) {
    const t = last10(number);
    if (t.length < 7) return "";
    const c = all.find((x) => String(x.numbers || "").split(" ").some((n) => n.endsWith(t)));
    return c ? c.name : "";
  }

  /** Puts a request on the phone's list and waits up to ~25 s for it to be done (the phone checks every 20 s). */
  async function command(fields, { wait = 25000 } = {}) {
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

  const queuedNote = (cmd) => cmd.done ? undefined :
    `Sent to the phone (request ${cmd.id}); it hasn't picked it up yet. The phone checks about every 20 seconds while it has signal - use phone_request_status to see the result.`;

  // ---- status ---------------------------------------------------------------------------------
  reg("phone_status",
    "Whether Dan's phone (Sierra Link) is connected: last check-in, whether it's in the truck, and when it last synced contacts, calls and texts for searching.",
    {},
    async () => {
      const { index, phone } = await indexStatus();
      return json({
        phoneLastSeen: phone ? `${ago(phone.at)} (${fmtDateTime(phone.at, ctx.tz)})` : "never - Sierra Link isn't signed in on a phone",
        inTruck: phone ? !!phone.inTruck : false,
        search: index ? {
          enabled: index.enabled !== false, lastSync: `${ago(index.at)} (${fmtDateTime(index.at, ctx.tz)})`,
          contacts: index.contacts ?? 0, calls: index.calls ?? 0, texts: index.texts ?? 0, keepsDays: index.days ?? null,
          googleAccount: index.googleAccount || undefined,
        } : "not turned on in Sierra Link yet",
      });
    });

  // ---- search -------------------------------------------------------------------------------
  reg("phone_search_contacts",
    "Search the contacts on Dan's phone (his Google contacts) by name, company, phone number or email, or list a contact group (label) such as 'Martin'.",
    {
      search: z.string().optional().describe("Name, company, part of a number, or email. Omit to list a group or everyone."),
      group: z.string().optional().describe("Only contacts in this group/label"),
      limit: z.number().int().min(1).max(200).optional().describe("Default 10. Only pass more when listing a whole group."),
    },
    async (a) => {
      await requireIndex();
      let cs = await loadPhoneContacts();
      if (a.group) { const g = norm(a.group); cs = cs.filter((c) => String(c.groups || "").split(" | ").some((x) => norm(x) === g)); }
      if (a.search) cs = matchContacts(cs, a.search);
      cs.sort((x, y) => x.name.localeCompare(y.name));
      const limit = a.limit ?? 10;
      return json({ count: cs.length, shown: Math.min(limit, cs.length), contacts: cs.slice(0, limit).map(contactOut) });
    });

  reg("phone_search_calls",
    "Search Dan's phone call log: by person (name or number), call type (missed, incoming, outgoing...) and date range. Newest first.",
    {
      person: z.string().optional().describe("Contact name or phone number"),
      type: z.enum(["incoming", "outgoing", "missed", "rejected", "blocked", "voicemail"]).optional(),
      since: z.string().optional().describe("From, as YYYY-MM-DD, YYYY-MM-DDTHH:MM (local), 'today'/'yesterday'"),
      until: z.string().optional().describe("Up to, same formats"),
      limit: z.number().int().min(1).max(200).optional(),
    },
    async (a) => {
      await requireIndex();
      const from = parseDate(a.since, ctx.tz);
      const to = parseDate(a.until, ctx.tz, { endOfDay: true });
      let q = space().collection("calls").orderBy("at", "desc");
      if (from) q = q.where("at", ">=", from);
      if (to) q = q.where("at", "<=", to);
      const snap = await q.limit(MAX_SCAN).get();
      const contacts = await loadPhoneContacts();
      let calls = snap.docs.map((d) => ({ id: d.id, ...d.data() }))
        .map((c) => ({ ...c, name: c.name || nameFor(contacts, c.number) }));
      if (a.type) calls = calls.filter((c) => c.type === a.type);
      if (a.person) {
        const n = norm(a.person); const d = last10(a.person);
        calls = calls.filter((c) => norm(c.name).includes(n) || (d.length >= 7 && last10(c.number).endsWith(d)));
      }
      const limit = a.limit ?? 30;
      return json({
        count: calls.length, shown: Math.min(limit, calls.length),
        calls: calls.slice(0, limit).map((c) => ({
          when: fmtDateTime(c.at, ctx.tz), type: c.type, name: c.name || undefined, number: c.number || undefined,
          duration: c.durationSec ? `${Math.floor(c.durationSec / 60)}m ${c.durationSec % 60}s` : undefined,
        })),
      });
    });

  reg("phone_search_texts",
    "Search Dan's text messages: by words in the message, person (name or number), and date range. Newest first. Verification-code texts are never stored. Chat-feature (RCS) messages are only included from when Sierra Link started saving them, and only ones he received.",
    {
      search: z.string().optional().describe("Words to look for in the message"),
      person: z.string().optional().describe("Contact name or phone number"),
      since: z.string().optional().describe("From, as YYYY-MM-DD, YYYY-MM-DDTHH:MM (local), 'today'/'yesterday'"),
      until: z.string().optional().describe("Up to, same formats"),
      limit: z.number().int().min(1).max(200).optional(),
    },
    async (a) => {
      await requireIndex();
      const from = parseDate(a.since, ctx.tz);
      const to = parseDate(a.until, ctx.tz, { endOfDay: true });
      let q = space().collection("texts").orderBy("at", "desc");
      if (from) q = q.where("at", ">=", from);
      if (to) q = q.where("at", "<=", to);
      const snap = await q.limit(MAX_SCAN).get();
      const contacts = await loadPhoneContacts();
      let texts = snap.docs.map((d) => ({ id: d.id, ...d.data() }))
        .map((t) => ({ ...t, name: t.name || nameFor(contacts, t.number) }));
      // A regular text can be seen twice (from its notification and from the text database): keep one.
      const seen = new Set();
      texts = texts.filter((t) => {
        const k = `${t.direction}|${norm(t.body)}|${Math.round((t.at || 0) / 180000)}`;
        if (seen.has(k)) return false;
        seen.add(k); return true;
      });
      if (a.search) { const n = norm(a.search); texts = texts.filter((t) => norm(t.body).includes(n)); }
      if (a.person) {
        const n = norm(a.person); const d = last10(a.person);
        texts = texts.filter((t) => norm(t.name).includes(n) || (d.length >= 7 && last10(t.number).endsWith(d)));
      }
      const limit = a.limit ?? 30;
      return json({
        count: texts.length, shown: Math.min(limit, texts.length),
        texts: texts.slice(0, limit).map((t) => ({
          when: fmtDateTime(t.at, ctx.tz), direction: t.direction === "out" ? "sent" : "received",
          name: t.name || undefined, number: t.number || undefined, text: t.body,
        })),
      });
    });

  // ---- actions on the phone ----------------------------------------------------------------
  const contactFields = {
    name: z.string().min(1),
    phones: z.array(z.string()).optional().describe("Phone numbers; prefix with a label like 'Work: ' if wanted"),
    emails: z.array(z.string()).optional(),
    company: z.string().optional(), title: z.string().optional(), address: z.string().optional(), notes: z.string().optional(),
    group: z.string().optional().describe("Contact group (Google label) to put them in, e.g. 'Martin'. Created if it doesn't exist."),
  };

  async function createOnPhone(c, { force = false } = {}) {
    if (!force) {
      const all = await loadPhoneContacts();
      const byName = all.filter((x) => norm(x.name) === norm(c.name));
      const nums = (c.phones || []).map(last10).filter((x) => x.length >= 7);
      const byNum = all.filter((x) => nums.some((n) => String(x.numbers || "").split(" ").some((y) => y.endsWith(n))));
      const dups = [...new Map([...byName, ...byNum].map((x) => [x.id, x])).values()];
      if (dups.length) return { duplicate: true, existing: dups.map(contactOut) };
    }
    const cmd = await command({
      kind: "createContact", name: c.name.trim(), phones: (c.phones || []).join(" | "), emails: (c.emails || []).join(" | "),
      company: c.company || "", title: c.title || "", address: c.address || "", notes: c.notes || "", group: c.group || "", force,
    });
    return { requestId: cmd.id, done: cmd.done, result: cmd.result || undefined, note: queuedNote(cmd) };
  }

  reg("phone_create_contact",
    "Add a contact to Dan's phone (saved to his Google contacts), optionally in a group. Checks the phone's contacts for the same name or number first and stops if one exists, unless force is true. Show Dan the details and get his OK before calling this.",
    { ...contactFields, force: z.boolean().optional().describe("Add even if a contact with that name or number exists") },
    async (a) => {
      await requireIndex();
      const r = await createOnPhone(a, { force: !!a.force });
      if (r.duplicate) return json({ created: false, reason: "Already on the phone. Use phone_add_to_group to group them, or force: true to add anyway.", existing: r.existing });
      return json({ requested: "createContact", ...r });
    });

  reg("phone_update_contact",
    "Change a contact on Dan's phone: rename it, set company/title/address/notes, add or remove phone numbers and emails, or put it in a group. Only the fields you pass change. Duplicate numbers and emails on the contact are collapsed to one each at the same time. Find the contact with phone_search_contacts first, then pass its id (or exact name). Read the change back to Dan and get his OK before calling this.",
    {
      contact: z.string().min(1).describe("Phone contact id from phone_search_contacts, or the exact name"),
      name: z.string().optional().describe("New name"),
      company: z.string().optional(), title: z.string().optional(), address: z.string().optional(),
      notes: z.string().optional().describe("Replaces the notes"), notesAppend: z.string().optional().describe("Adds a line to the notes instead"),
      addPhones: z.array(z.string()).optional().describe("Numbers to add; prefix with a label like 'Work: ' if wanted"),
      removePhones: z.array(z.string()).optional(),
      addEmails: z.array(z.string()).optional(), removeEmails: z.array(z.string()).optional(),
      group: z.string().optional().describe("Also put the contact in this group (Google label)"),
    },
    async (a) => {
      await requireIndex();
      const all = await loadPhoneContacts();
      const picked = resolveByName(all, a.contact, "phone contact");
      const fields = { kind: "updateContact", contactId: picked.id, find: picked.name };
      for (const k of ["name", "company", "title", "address", "notes", "notesAppend", "group"]) if (a[k] !== undefined && String(a[k]).trim()) fields[k] = String(a[k]).trim();
      for (const k of ["addPhones", "removePhones", "addEmails", "removeEmails"]) if (Array.isArray(a[k]) && a[k].length) fields[k] = a[k].join(" | ");
      if (Object.keys(fields).length === 3) throw new ToolError("Nothing to change - pass at least one field.");
      const cmd = await command(fields);
      return json({ requested: "updateContact", contact: picked.name, done: cmd.done, result: cmd.result || undefined, requestId: cmd.id, note: queuedNote(cmd) });
    });

  reg("phone_delete_contact",
    "Delete a contact from Dan's phone. Irreversible. Find it with phone_search_contacts, tell Dan exactly which contact (name and numbers) will be deleted, and only call this after he says yes, with confirmed: true.",
    { contact: z.string().min(1).describe("Phone contact id from phone_search_contacts, or the exact name"), confirmed: z.boolean().describe("Must be true - Dan said yes to deleting this contact") },
    async (a) => {
      if (a.confirmed !== true) throw new ToolError("Not deleted: ask Dan first, then call again with confirmed: true.");
      await requireIndex();
      const all = await loadPhoneContacts();
      const picked = resolveByName(all, a.contact, "phone contact");
      const cmd = await command({ kind: "deleteContact", contactId: picked.id, find: picked.name });
      return json({ requested: "deleteContact", contact: picked.name, done: cmd.done, result: cmd.result || undefined, requestId: cmd.id, note: queuedNote(cmd) });
    });

  reg("phone_add_to_group",
    "Put contacts already on Dan's phone into a contact group (Google label), creating the group if needed. Pass contact names or ids from phone_search_contacts.",
    { contacts: z.array(z.string()).min(1), group: z.string().min(1) },
    async (a) => {
      await requireIndex();
      const all = await loadPhoneContacts();
      const picked = a.contacts.map((q) => resolveByName(all, q, "phone contact"));
      const cmd = await command({ kind: "addToGroup", group: a.group.trim(), contactIds: picked.map((c) => c.id).join(" | "), names: picked.map((c) => c.name).join(" | ") });
      return json({ requested: "addToGroup", group: a.group, contacts: picked.map((c) => c.name), done: cmd.done, result: cmd.result || undefined, requestId: cmd.id, note: queuedNote(cmd) });
    });

  reg("phone_send_text",
    "Draft a text from Dan's phone. It is NOT sent until Dan taps Send on the phone's notification. Read the text back to Dan and get his OK before calling this.",
    { to: z.string().min(1).describe("Contact name or phone number"), text: z.string().min(1) },
    async (a) => {
      await requireIndex();
      const cmd = await command({ kind: "claudeText", to: a.to.trim(), text: a.text }, { wait: 8000 });
      return json({
        requested: "claudeText", requestId: cmd.id, to: a.to,
        note: "Waiting for Dan to tap Send (or Cancel) on his phone. phone_request_status shows whether it went.",
        result: cmd.result || undefined,
      });
    });

  reg("phone_request_status",
    "The result of something sent to the phone (create, update or delete contact, group, text) by its request id.",
    { requestId: z.string().min(1) },
    async (a) => {
      const d = (await space().collection("commands").doc(a.requestId).get()).data();
      if (!d) throw new ToolError("No request with that id (finished requests are cleared after a day).");
      return json({ kind: d.kind, sent: fmtDateTime(d.at, ctx.tz), done: !!d.done, result: d.result || (d.done ? "" : "Not picked up by the phone yet.") });
    });

  // ---- copying between Crewsync and the phone ------------------------------------------------
  reg("copy_contact_to_phone",
    "Copy Crewsync contacts (from the active workspace) to Dan's phone, optionally into a group such as 'Martin'. Contacts already on the phone (same name or number) are skipped and listed. Show Dan the list and get his OK first.",
    { contacts: z.array(z.string()).min(1).describe("Crewsync contact names or ids"), group: z.string().optional() },
    async (a) => {
      await requireIndex();
      const crew = await loadContacts(ctx);
      const results = [];
      const skipped = [];
      for (const q of a.contacts) {
        const c = resolveByName(crew, q, "Crewsync contact");
        const r = await createOnPhone({
          name: c.name,
          phones: [c.phone && `Mobile: ${c.phone}`, c.secondaryPhone && `Work: ${c.secondaryPhone}`].filter(Boolean),
          emails: [c.email, c.secondaryEmail].filter(Boolean),
          company: c.company || "", title: c.jobTitle || "", address: c.address || "", notes: c.notes || "", group: a.group || "",
        });
        if (r.duplicate) skipped.push({ name: c.name, alreadyOnPhone: r.existing.map((x) => x.name) });
        else results.push({ name: c.name, done: r.done, result: r.result, requestId: r.requestId });
      }
      return json({
        copied: results, skipped,
        note: skipped.length && a.group ? "To put the skipped ones in the group too, use phone_add_to_group with their phone contact names." : undefined,
      });
    });

  reg("copy_phone_contact_to_crewsync",
    "Copy a contact from Dan's phone into Crewsync contacts (active workspace). Stops if Crewsync already has a contact with that name. Show Dan the details and get his OK first.",
    { contact: z.string().min(1).describe("Phone contact name or id"), type: z.enum(["Company", "Subcontractor"]).optional() },
    async (a) => {
      await requireIndex();
      const p = resolveByName(await loadPhoneContacts(), a.contact, "phone contact");
      const crew = await loadContacts(ctx);
      const dup = crew.find((c) => norm(c.name) === norm(p.name));
      if (dup) throw new ToolError(`Crewsync already has "${dup.name}" (id ${dup.id}). Use update_contact to change it.`);
      const nums = String(p.phones || "").split(" | ").map((s) => s.replace(/^[^:]*:\s*/, "").trim()).filter(Boolean);
      const mails = String(p.emails || "").split(" | ").map((s) => s.trim()).filter(Boolean);
      const ref = ctx.db.collection("contacts").doc();
      const doc = {
        id: ref.id, environmentId: ctx.envId, name: p.name, jobTitle: p.title || "", company: p.company || "",
        email: mails[0] || "", secondaryEmail: mails[1] || "", phone: nums[0] || "", secondaryPhone: nums[1] || "",
        address: p.address || "", notes: p.notes || "", type: a.type || "Subcontractor",
      };
      await ref.set(doc);
      return json({ created: true, workspace: ctx.envName || ctx.envId, contact: doc });
    });
}

module.exports = { registerPhoneTools };
