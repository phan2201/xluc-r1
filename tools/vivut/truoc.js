globalThis.performance ??= { now: () => MAY.now(), timeOrigin: 0 };
globalThis.TextDecoder ??= class { decode(b) { return b ? MAY.utf8(b instanceof Uint8Array ? b : new Uint8Array(b)) : ''; } };
globalThis.console ??= { log: (...a) => MAY.noi(a.join(' ')), warn: (...a) => MAY.noi(a.join(' ')), error: (...a) => MAY.noi(a.join(' ')) };
globalThis.setTimeout ??= (f) => { Promise.resolve().then(f); return 0; };
globalThis.clearTimeout ??= () => {};
globalThis.queueMicrotask ??= (f) => Promise.resolve().then(f);
globalThis.TextEncoder ??= class { encode(s) { const t = unescape(encodeURIComponent(s)); return Uint8Array.from(t, (c) => c.charCodeAt(0)); } };
