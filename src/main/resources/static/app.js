// The web client's script. Design: docs/intent/web-client/web-client-design.md
//
// The page asks the server who is signed in (GET /api/me) and shows exactly one of four states:
// checking, signed in, signed out or unavailable. It never guesses from local storage.

const STATES = ['checking', 'signed-in', 'signed-out', 'unavailable'];
const ME_TIMEOUT_MS = 10_000;
const SIGN_IN_FAILED = "Sign-in with Facebook didn't complete. Please try again.";
const SIGN_OUT_FAILED = "Sign-out didn't work. Please try again.";

const $ = (id) => document.getElementById(id);

/** Shows one state and hides the others. */
// @spec WEB-STATE-008
function show(state) {
  for (const s of STATES) {
    $(s).hidden = s !== state;
  }
}

/** Puts a message in the live region, which screen readers announce. */
// @spec WEB-A11Y-002
function say(text) {
  $('message').textContent = text;
}

/**
 * Asks GET /api/me and says what the answer means: signed in (with the person), signed out, or
 * unavailable. No answer within 10 seconds, any other status, or an unreadable 200 body is
 * unavailable.
 */
// @spec WEB-STATE-001, WEB-STATE-005, WEB-STATE-010, WEB-STATE-011
async function askMe() {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), ME_TIMEOUT_MS);
  try {
    const response = await fetch('/api/me', {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
      cache: 'no-store',
      signal: controller.signal,
    });
    if (response.status === 401) {
      return { state: 'signed-out' };
    }
    if (response.status !== 200) {
      return { state: 'unavailable' };
    }
    const me = await response.json();
    if (me === null || typeof me !== 'object' || Array.isArray(me) || typeof me.displayName !== 'string') {
      return { state: 'unavailable' };
    }
    return { state: 'signed-in', me };
  } catch {
    return { state: 'unavailable' };
  } finally {
    clearTimeout(timer);
  }
}

/** Shows the state an askMe() answer stands for. */
// @spec WEB-STATE-003, WEB-STATE-004, WEB-STATE-005
function render(answer) {
  if (answer.state === 'signed-in') {
    showPerson(answer.me);
  }
  show(answer.state);
}

/** Fills in the signed-in person: name as text, picture or initials. */
// @spec WEB-USER-001, WEB-USER-002, WEB-USER-003
function showPerson(me) {
  $('display-name').textContent = me.displayName;
  const picture = $('picture');
  const initials = $('initials');
  initials.textContent = initialsOf(me.displayName);
  picture.alt = me.displayName;
  const showInitials = () => {
    picture.hidden = true;
    initials.hidden = false;
  };
  if (typeof me.pictureUrl === 'string' && me.pictureUrl !== '') {
    picture.onerror = showInitials;
    picture.hidden = false;
    initials.hidden = true;
    picture.src = me.pictureUrl;
  } else {
    picture.onerror = null;
    picture.removeAttribute('src');
    showInitials();
  }
}

/**
 * The first whole user-perceived character of each of the first two words, uppercased. Words are
 * separated by runs of whitespace; an accented letter or an emoji is never split.
 */
// @spec WEB-USER-004
function initialsOf(name) {
  const graphemes = new Intl.Segmenter(undefined, { granularity: 'grapheme' });
  return name.trim().split(/\s+/).filter((w) => w !== '').slice(0, 2)
    .map((word) => {
      const first = graphemes.segment(word)[Symbol.iterator]().next().value;
      return first ? first.segment.toLocaleUpperCase() : '';
    })
    .join('');
}

/** The value of a cookie the page can read, or null. */
function cookie(name) {
  for (const part of document.cookie.split(';')) {
    const [key, ...value] = part.trim().split('=');
    if (key === name) {
      return decodeURIComponent(value.join('='));
    }
  }
  return null;
}

function postSignOut() {
  return fetch('/api/sign-out', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'X-XSRF-TOKEN': cookie('XSRF-TOKEN') ?? '' },
  }).catch(() => null);
}

/**
 * Signs out. A 403 means the CSRF token was stale: ask /api/me for a fresh one and try once more,
 * unless /api/me says the session has already ended.
 */
// @spec WEB-SIGNOUT-001, WEB-SIGNOUT-002, WEB-SIGNOUT-003, WEB-SIGNOUT-004, WEB-SIGNOUT-005, WEB-SIGNOUT-006
async function signOut() {
  const button = $('sign-out');
  button.disabled = true;
  say('');
  try {
    let response = await postSignOut();
    if (response !== null && response.status === 403) {
      const fresh = await askMe();
      if (fresh.state === 'signed-out') {
        show('signed-out');
        return;
      }
      response = fresh.state === 'signed-in' ? await postSignOut() : null;
    }
    if (response !== null && response.status === 204) {
      show('signed-out');
    } else {
      say(SIGN_OUT_FAILED);
    }
  } finally {
    button.disabled = false;
  }
}

/** Try again: ask once more, with the button disabled while asking. */
// @spec WEB-STATE-006, WEB-STATE-007
async function tryAgain() {
  const button = $('try-again');
  button.disabled = true;
  try {
    render(await askMe());
  } finally {
    button.disabled = false;
  }
}

/** Shows the sign-in failure message, then takes signin=failed out of the address bar. */
// @spec WEB-OUTCOME-001, WEB-OUTCOME-002
function showSignInOutcome() {
  if (new URLSearchParams(location.search).get('signin') === 'failed') {
    say(SIGN_IN_FAILED);
    history.replaceState(history.state, '', location.pathname + location.hash);
  }
}

// @spec WEB-STATE-002
async function load() {
  show('checking');
  render(await askMe());
}

$('sign-out').addEventListener('click', signOut);
$('try-again').addEventListener('click', tryAgain);

// Shown again from the back/forward cache: the session may have changed, so ask again.
// @spec WEB-STATE-009
window.addEventListener('pageshow', (event) => {
  if (event.persisted) {
    load();
  }
});

/**
 * Hides the logo if it fails to load, leaving the name and tagline. The image may already have
 * failed before this script ran, so a finished image is checked by decoding it.
 */
// @spec WEB-BRAND-015
function hideBrokenLogo() {
  const logo = $('logo');
  const hide = () => {
    logo.hidden = true;
  };
  logo.addEventListener('error', hide);
  if (logo.complete) {
    logo.decode().catch(hide);
  }
}

hideBrokenLogo();

// JavaScript is running, so the message saying the app needs it goes.
// @spec WEB-PAGE-005
$('needs-javascript').remove();

showSignInOutcome();
load();
