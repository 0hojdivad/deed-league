// The web client's script. Designs: docs/intent/web-client/web-client-design.md and
// docs/intent/friends/friends-design.md (the friends and invitation views) and
// docs/intent/deeds/deeds-design.md (the deeds view and balances).
//
// The page asks the server who is signed in (GET /api/me) and shows the view for its path: home at
// "/", deeds at "/deeds", friends at "/friends", and the invitation at "/join/<token>". It never guesses from local
// storage. Links between views change the address with the History API, without reloading.

const CONTAINERS = ['checking', 'signed-in', 'signed-out', 'unavailable', 'friends', 'deeds', 'invitation'];
const ME_TIMEOUT_MS = 10_000;
const SIGN_IN_FAILED = "Sign-in with Facebook didn't complete. Please try again.";
const SIGN_OUT_FAILED = "Sign-out didn't work. Please try again.";
const FACEBOOK_FOUND = 'Your Facebook friends on DeedLeague are now in your suggestions.';
const FACEBOOK_FAILED = "Your Facebook friends couldn't be found. Please try again.";
const SOMETHING_FAILED = "That didn't work. Please try again.";
const DEED_CHANGED = 'That deed has changed. Here it is as it is now.';

const $ = (id) => document.getElementById(id);

/** The signed-in person from the last /api/me answer, or null. */
let me = null;

/** Shows one container (a state or a view) and hides the others. */
// @spec WEB-STATE-008, WEB-ROUTE-002
function show(container) {
  for (const c of CONTAINERS) {
    $(c).hidden = c !== container;
  }
}

/** Puts a message in the live region, which screen readers announce. */
// @spec WEB-A11Y-002
function say(text) {
  $('message').textContent = text;
}

/** The view for the current path. */
// @spec WEB-ROUTE-002
function currentView() {
  const path = location.pathname;
  if (path === '/friends') {
    return 'friends';
  }
  if (path === '/deeds') {
    return 'deeds';
  }
  if (path.startsWith('/join/')) {
    return 'invitation';
  }
  return 'home';
}

/** Whether a same-site path is one of the page's views (and so needs no reload). */
function isView(path) {
  return path === '/' || path === '/friends' || path === '/deeds' || path.startsWith('/join/');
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
    const body = await response.json();
    if (body === null || typeof body !== 'object' || Array.isArray(body) || typeof body.displayName !== 'string') {
      return { state: 'unavailable' };
    }
    return { state: 'signed-in', me: body };
  } catch {
    return { state: 'unavailable' };
  } finally {
    clearTimeout(timer);
  }
}

/** Shows what an askMe() answer means for the current view. */
// @spec WEB-STATE-003, WEB-STATE-004, WEB-STATE-005, WEB-ROUTE-002, FRND-UI-006, DEED-UI-008
function render(answer) {
  me = answer.state === 'signed-in' ? answer.me : null;
  const view = currentView();
  if (answer.state === 'unavailable') {
    show('unavailable');
  } else if (view === 'invitation') {
    show('invitation');
    showInvitation();
  } else if (answer.state === 'signed-out') {
    show('signed-out');
  } else if (view === 'friends') {
    show('friends');
    showFriends();
  } else if (view === 'deeds') {
    show('deeds');
    showDeeds();
  } else {
    showPerson(answer.me);
    show('signed-in');
  }
}

/** Fills in the signed-in person: name as text, picture or initials. */
// @spec WEB-USER-001, WEB-USER-002, WEB-USER-003
function showPerson(person) {
  $('display-name').textContent = person.displayName;
  const picture = $('picture');
  const initials = $('initials');
  initials.textContent = initialsOf(person.displayName);
  picture.alt = person.displayName;
  const showInitials = () => {
    picture.hidden = true;
    initials.hidden = false;
  };
  if (typeof person.pictureUrl === 'string' && person.pictureUrl !== '') {
    picture.onerror = showInitials;
    picture.hidden = false;
    initials.hidden = true;
    picture.src = person.pictureUrl;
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

/** Calls the API, sending the CSRF token for anything that changes state. Null if the request failed. */
function api(method, path, body) {
  const headers = { Accept: 'application/json' };
  if (method !== 'GET') {
    headers['X-XSRF-TOKEN'] = cookie('XSRF-TOKEN') ?? '';
  }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  return fetch(path, {
    method,
    credentials: 'same-origin',
    cache: 'no-store',
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  }).catch(() => null);
}

async function json(response) {
  try {
    return await response.json();
  } catch {
    return null;
  }
}

function postSignOut() {
  return api('POST', '/api/sign-out');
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
      me = null;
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

/**
 * Shows the message an outcome in the query string carries (a failed sign-in; the Facebook friends
 * outcome), then takes the query string out of the address bar.
 */
// @spec WEB-OUTCOME-001, WEB-OUTCOME-002, FRND-PAGE-010, FRND-UI-002
function showOutcome() {
  const query = new URLSearchParams(location.search);
  let message = null;
  if (query.get('signin') === 'failed') {
    message = SIGN_IN_FAILED;
  } else if (location.pathname === '/friends' && query.get('facebook') === 'found') {
    message = FACEBOOK_FOUND;
  } else if (location.pathname === '/friends' && query.get('facebook') === 'failed') {
    message = FACEBOOK_FAILED;
  }
  if (message !== null) {
    say(message);
    history.replaceState(history.state, '', location.pathname + location.hash);
  }
}

// ---------------------------------------------------------------------------------------------
// Sharing links

/** Shares a link with the phone's share sheet where there is one. */
// @spec FRND-MSG-007
function setUpSharing(container, getLink) {
  const share = container.querySelector('.share-link');
  const copy = container.querySelector('.copy-link');
  share.hidden = typeof navigator.share !== 'function';
  share.onclick = async () => {
    const link = getLink();
    if (link) {
      try {
        await navigator.share({ title: link.title, text: link.message, url: link.url });
      } catch {
        // The person closed the share sheet.
      }
    }
  };
  copy.onclick = async () => {
    const link = getLink();
    if (link) {
      try {
        await navigator.clipboard.writeText(link.url);
        say('Link copied.');
      } catch {
        say(SOMETHING_FAILED);
      }
    }
  };
}

// ---------------------------------------------------------------------------------------------
// The friends view

let personalLink = null;

function element(tag, className, text) {
  const e = document.createElement(tag);
  if (className) {
    e.className = className;
  }
  if (text !== undefined) {
    e.textContent = text;
  }
  return e;
}

/** A list item for a person: their name as text, then the given buttons. */
// @spec FRND-UI-005
function personItem(user, attribute, id, buttons, detail) {
  const li = element('li');
  li.setAttribute(attribute, String(id));
  const name = element('span', 'person-name', user.displayName);
  li.append(name);
  if (detail) {
    li.append(element('span', 'person-detail', detail));
  }
  const actions = element('span', 'person-actions');
  for (const [className, label, action] of buttons) {
    const b = element('button', className, label);
    b.type = 'button';
    b.onclick = async () => {
      b.disabled = true;
      try {
        await action();
      } finally {
        b.disabled = false;
      }
    };
    actions.append(b);
  }
  li.append(actions);
  return li;
}

/** Runs a friends API call, then redraws the view; a failure says so. */
async function act(method, path, body) {
  const response = await api(method, path, body);
  if (response === null || response.status >= 400) {
    say(SOMETHING_FAILED);
  }
  await showFriends();
}

/** Fills the friends view from the API. */
// @spec FRND-UI-001, FRND-UI-003, FRND-UI-004
async function showFriends() {
  const [friendsR, requestsR, suggestionsR, linkR, balancesR] = await Promise.all([
    api('GET', '/api/friends'), api('GET', '/api/friend-requests'),
    api('GET', '/api/suggestions'), api('GET', '/api/invite-link'), api('GET', '/api/balances')]);
  if ([friendsR, requestsR, suggestionsR, linkR, balancesR].some((r) => r === null || r.status !== 200)) {
    render(await askMe());
    return;
  }
  const friends = await json(friendsR);
  const requests = await json(requestsR);
  const suggestions = await json(suggestionsR);
  personalLink = await json(linkR);
  const balances = new Map((await json(balancesR)).map((b) => [b.friend.id, b]));

  $('friend-list').replaceChildren(...friends.map((f) => {
    const li = personItem(f, 'data-user-id', f.id, [
      ['remove secondary', 'Remove', async () => {
        if (confirm(`Remove ${f.displayName} from your friends?`)) {
          await act('DELETE', `/api/friends/${f.id}`);
        }
      }],
    ]);
    li.querySelector('.person-name').after(element('span', 'balance', balanceText(f, balances.get(f.id))));
    return li;
  }));
  $('no-friends').hidden = friends.length > 0;

  $('incoming').replaceChildren(...requests.incoming.map((r) => personItem(r.user, 'data-request-id', r.id, [
    ['accept', 'Accept', () => act('POST', `/api/friend-requests/${r.id}/accept`)],
    ['decline secondary', 'Decline', () => act('POST', `/api/friend-requests/${r.id}/decline`)],
  ], 'wants to be friends')));
  $('outgoing').replaceChildren(...requests.outgoing.map((r) => personItem(r.user, 'data-request-id', r.id, [
    ['cancel secondary', 'Cancel', () => act('DELETE', `/api/friend-requests/${r.id}`)],
  ], 'request sent')));
  $('no-requests').hidden = requests.incoming.length + requests.outgoing.length > 0;

  $('suggestions').replaceChildren(...suggestions.map((s) => personItem(s, 'data-user-id', s.id, [
    ['add', 'Add', () => act('POST', '/api/friend-requests', { userId: s.id })],
    ['dismiss secondary', 'Dismiss', () => act('POST', `/api/suggestions/${s.id}/dismiss`)],
  ], s.source === 'facebook' ? 'Facebook friend'
    : `${s.sharedFriends} shared friend${s.sharedFriends === 1 ? '' : 's'}`)));
  $('no-suggestions').hidden = suggestions.length > 0;

  $('invite-link').textContent = personalLink.url;
}

/** "You're 12 ahead", "Sam is 30 ahead" or "All square". */
// @spec DEED-BAL-002
function balanceText(friend, balance) {
  const mine = balance ? balance.mine : 0;
  const theirs = balance ? balance.theirs : 0;
  if (mine > theirs) {
    return `You're ${mine - theirs} ahead`;
  }
  if (theirs > mine) {
    return `${friend.displayName} is ${theirs - mine} ahead`;
  }
  return 'All square';
}

async function resetLink() {
  if (confirm('Make a new link? Your current link will stop working.')) {
    await act('POST', '/api/invite-link/reset');
  }
}

// ---------------------------------------------------------------------------------------------
// The deeds view

let newInviteLink = null;

/** A fresh copy of the points guide. */
// @spec DEED-GUIDE-001
function pointsGuide() {
  return $('points-guide').content.firstElementChild.cloneNode(true);
}

/** Today in the browser's time zone, as YYYY-MM-DD. */
function localToday() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** Runs a deeds API call and redraws the view; a changed deed or other failure says so. */
// @spec DEED-UI-007
async function deedAct(method, path, body) {
  const response = await api(method, path, body);
  if (response === null || response.status >= 400) {
    const problem = response === null ? null : await json(response);
    say(problem && problem.error === 'deed_changed' ? DEED_CHANGED : SOMETHING_FAILED);
  } else {
    say('');
  }
  await showDeeds();
}

function deedButton(className, label, action) {
  const b = element('button', className, label);
  b.type = 'button';
  b.onclick = async () => {
    b.disabled = true;
    try {
      await action();
    } finally {
      b.disabled = false;
    }
  };
  return b;
}

/** One deed: who with, who did it, what, points, day and status (all as text), and its buttons. */
// @spec DEED-UI-003, DEED-UI-004, DEED-UI-005, DEED-UI-006
function deedItem(d, list) {
  const li = element('li');
  li.setAttribute('data-deed-id', String(d.id));
  const other = d.with ? d.with.displayName : d.inviteeName;
  const summary = d.iDidIt ? `You did this for ${other}` : `${other} did this for you`;
  li.append(element('span', 'deed-who', summary));
  li.append(element('span', 'deed-description', d.description));
  li.append(element('span', 'deed-meta', `${d.points} points · ${d.happenedOn} · ${d.status}`));
  const actions = element('span', 'deed-actions');
  const url = `/api/deeds/${d.id}`;
  if (list === 'waiting-on-me' && d.status === 'pending') {
    actions.append(deedButton('confirm', 'Confirm', () => deedAct('POST', `${url}/confirm`)));
    actions.append(deedButton('decline secondary', 'Decline', () => deedAct('POST', `${url}/decline`)));
    if (d.changes < 3) {
      actions.append(deedButton('change-points secondary', 'Change points', async () => openPointsEditor(li, d)));
    }
  }
  if (list === 'waiting-on-me' && d.removalAskedBy === 'them') {
    li.append(element('span', 'deed-meta', `${other} asks to remove this deed`));
    actions.append(deedButton('agree', 'Agree', () => deedAct('POST', `${url}/removal/agree`)));
    actions.append(deedButton('refuse secondary', 'Refuse', () => deedAct('POST', `${url}/removal/refuse`)));
  }
  if (list === 'waiting-on-them' && d.status === 'pending' && d.iCreatedIt) {
    actions.append(deedButton('withdraw secondary', 'Withdraw', () => deedAct('POST', `${url}/withdraw`)));
  }
  if (d.removalAskedBy === 'me') {
    actions.append(deedButton('cancel-removal secondary', 'Cancel request', () => deedAct('DELETE', `${url}/removal`)));
  }
  if (list === 'deed-history' && d.status === 'confirmed' && d.removalAskedBy === null) {
    actions.append(deedButton('ask-remove secondary', 'Ask to remove', () => deedAct('POST', `${url}/removal`)));
  }
  li.append(actions);
  if (typeof d.inviteLink === 'string') {
    const invite = element('span', 'deed-invite');
    invite.append(element('span', 'invite-link link-text', d.inviteLink));
    const share = element('button', 'share-link secondary', 'Share');
    share.type = 'button';
    const copy = element('button', 'copy-link secondary', 'Copy link');
    copy.type = 'button';
    invite.append(share, copy);
    li.append(invite);
    setUpSharing(invite, () => ({ url: d.inviteLink, title: '', message: d.description }));
  }
  return li;
}

/** The inline editor for changing a deed's points, with the guide beside it. */
// @spec DEED-UI-003, DEED-GUIDE-001
function openPointsEditor(li, d) {
  if (li.querySelector('.points-editor')) {
    return;
  }
  const editor = element('span', 'points-editor');
  const input = element('input', 'points-input');
  input.type = 'number';
  input.min = '1';
  input.max = '100';
  input.step = '1';
  input.value = String(d.points);
  input.setAttribute('aria-label', 'New points (1 to 100)');
  editor.append(input, deedButton('save-points', 'Save points',
    () => deedAct('POST', `/api/deeds/${d.id}/points`, { points: Number(input.value) })), pointsGuide());
  li.append(editor);
  input.focus();
}

/** Fills the deeds view: the form's friends, and the three lists. */
// @spec DEED-UI-001, DEED-UI-003, DEED-UI-004, DEED-UI-005
async function showDeeds() {
  const [friendsR, deedsR] = await Promise.all([api('GET', '/api/friends'), api('GET', '/api/deeds')]);
  if ([friendsR, deedsR].some((r) => r === null || r.status !== 200)) {
    render(await askMe());
    return;
  }
  const friends = await json(friendsR);
  const deeds = await json(deedsR);
  const select = $('deed-with');
  const chosen = select.value;
  const options = friends.map((f) => {
    const o = element('option', '', f.displayName);
    o.value = String(f.id);
    return o;
  });
  const invitee = element('option', '', 'Someone not on DeedLeague yet');
  invitee.value = 'invitee';
  const choose = element('option', '', 'Choose who…');
  choose.value = '';
  choose.disabled = true;
  select.replaceChildren(choose, ...options, invitee);
  select.value = '';
  if ([...select.options].some((o) => o.value === chosen)) {
    select.value = chosen;
  }
  $('invitee-row').hidden = select.value !== 'invitee';
  if (!$('new-day').value) {
    $('new-day').value = localToday();
  }
  if (!$('record-deed').querySelector('.points-guide')) {
    $('new-points').parentElement.after(pointsGuide());
  }
  $('waiting-on-me').replaceChildren(...deeds.waitingOnMe.map((d) => deedItem(d, 'waiting-on-me')));
  $('waiting-on-them').replaceChildren(...deeds.waitingOnThem.map((d) => deedItem(d, 'waiting-on-them')));
  $('deed-history').replaceChildren(...deeds.history.map((d) => deedItem(d, 'deed-history')));
}

/** Records the deed in the form; a deed with an invitee shows its link to share. */
// @spec DEED-UI-001, DEED-UI-002
async function recordDeed(event) {
  event.preventDefault();
  const button = $('record');
  button.disabled = true;
  try {
    const withValue = $('deed-with').value;
    if (withValue === '') {
      say(`Please check the ${FIELD_NAMES.with}.`);
      return;
    }
    const body = {
      iDidIt: document.querySelector('input[name=who]:checked').value === 'me',
      description: $('new-description').value,
      points: Number($('new-points').value),
      happenedOn: $('new-day').value,
    };
    if (withValue === 'invitee') {
      body.inviteeName = $('invitee-name').value;
    } else {
      body.friendId = Number(withValue);
    }
    const response = await api('POST', '/api/deeds', body);
    const result = response === null ? null : await json(response);
    if (response !== null && response.status === 201) {
      say('');
      $('new-description').value = '';
      $('invitee-name').value = '';
      newInviteLink = result.inviteLink ? { url: result.inviteLink, title: '', message: result.description } : null;
      $('new-invite-link').textContent = newInviteLink ? newInviteLink.url : '';
      $('new-invite').hidden = newInviteLink === null;
    } else if (result && result.error === 'invalid_deed') {
      say(`Please check the ${FIELD_NAMES[result.field] ?? 'deed'}.`);
    } else if (result && result.error === 'too_many_pending') {
      say('Too many deeds are already waiting on them. Wait for some answers first.');
    } else {
      say(SOMETHING_FAILED);
    }
  } finally {
    button.disabled = false;
  }
  await showDeeds();
}

const FIELD_NAMES = {
  with: 'person', description: 'description', points: 'points (1 to 100)', happenedOn: 'day', inviteeName: 'name',
};

// ---------------------------------------------------------------------------------------------
// The development sign-in link

/**
 * Where the development sign-in is, when the server offers it (only under bootRun, to the machine
 * itself): the content of its tag. The address is never written here, so the jar holds no part of it.
 */
// @spec ACCT-DEV-011
const DEV_SIGN_IN = document.querySelector('meta[name="deedleague-dev-sign-in"]')?.getAttribute('content') || null;

if (DEV_SIGN_IN !== null) {
  $('dev-sign-in-link').href = DEV_SIGN_IN;
  $('dev-sign-in-link').hidden = false;
}

// ---------------------------------------------------------------------------------------------
// The invitation view

let invitation = null;

const INVITATION_PARTS = ['invitation-details', 'invitation-sign-in', 'invitation-dev-sign-in', 'invitation-actions',
  'invitation-done', 'invitation-own', 'invitation-friends', 'invitation-gone', 'deed-description', 'inviter-picture'];

/** The token in the address, as typed (the browser keeps the path URL-encoded). */
function invitationToken() {
  const raw = location.pathname.slice('/join/'.length);
  try {
    return decodeURIComponent(raw);
  } catch {
    return raw;
  }
}

/** Shows only the given parts of the invitation view. */
function showParts(...parts) {
  for (const p of INVITATION_PARTS) {
    $(p).hidden = !parts.includes(p);
  }
}

/** Fills the invitation view for the visitor: signed out, the inviter, already a friend, or invited. */
// @spec FRND-PAGE-001, FRND-PAGE-004, FRND-PAGE-007, FRND-PAGE-008, FRND-PAGE-009
async function showInvitation() {
  showParts();
  const response = await api('GET', `/api/invitations/${encodeURIComponent(invitationToken())}`);
  if (response === null || (response.status !== 200 && response.status !== 410)) {
    show('unavailable');
    return;
  }
  invitation = response.status === 200 ? await json(response) : null;
  if (invitation === null) {
    showParts('invitation-gone');
    return;
  }
  const inviter = invitation.inviter;
  $('inviter-name').textContent = inviter.displayName;
  $('invitation-title').textContent = invitation.title;
  $('invitation-message').textContent = invitation.message;
  const picture = $('inviter-picture');
  const parts = ['invitation-details'];
  if (typeof inviter.pictureUrl === 'string' && inviter.pictureUrl !== '') {
    picture.alt = inviter.displayName;
    picture.onerror = () => {
      picture.hidden = true;
    };
    picture.src = inviter.pictureUrl;
    parts.push('inviter-picture');
  }
  const description = invitation.deed && invitation.deed.description;
  if (typeof description === 'string') {
    $('deed-description').textContent = description;
    parts.push('deed-description');
  }

  if (me === null) {
    $('invitation-sign-in').href = '/oauth2/authorization/facebook?return=' + encodeURIComponent(location.pathname);
    if (DEV_SIGN_IN !== null) {
      $('invitation-dev-sign-in').href = DEV_SIGN_IN + '?return=' + encodeURIComponent(location.pathname);
      parts.push('invitation-dev-sign-in');
    }
    showParts(...parts, 'invitation-sign-in');
  } else if (me.id === inviter.id) {
    showParts(...parts, 'invitation-own');
  } else if (invitation.kind === 'personal' && await isFriend(inviter.id)) {
    $('invitation-friends').textContent = `You and ${inviter.displayName} are already friends.`;
    showParts('invitation-friends');
  } else {
    showParts(...parts, 'invitation-actions');
  }
}

async function isFriend(id) {
  const response = await api('GET', '/api/friends');
  const friends = response !== null && response.status === 200 ? await json(response) : [];
  return Array.isArray(friends) && friends.some((f) => f.id === id);
}

/** Accept: become friends (and receive the deed); the outcome replaces the buttons. */
// @spec FRND-PAGE-005
async function acceptInvitation() {
  const button = $('accept');
  button.disabled = true;
  try {
    const response = await api('POST', `/api/invitations/${encodeURIComponent(invitationToken())}/accept`);
    const body = response === null ? null : await json(response);
    if (response !== null && response.status === 200) {
      $('invitation-done').textContent = `You and ${invitation.inviter.displayName} are now friends.`;
      showParts('invitation-details', 'invitation-done');
    } else if (response !== null && response.status === 410) {
      showParts('invitation-gone');
    } else if (body && body.error === 'already_friends') {
      $('invitation-friends').textContent = `You and ${invitation.inviter.displayName} are already friends.`;
      showParts('invitation-friends');
    } else {
      say(SOMETHING_FAILED);
    }
  } finally {
    button.disabled = false;
  }
}

/** No thanks: leave the invitation as it is and go home. */
// @spec FRND-PAGE-006
function declineInvitation() {
  navigate('/');
}

/** The link to share from one's own invitation page: this page's address. */
function ownInvitationLink() {
  return invitation === null ? null
    : { url: location.origin + location.pathname, title: invitation.title, message: invitation.message };
}

// ---------------------------------------------------------------------------------------------
// Routing

/** Shows the view at {@code path} without reloading, adding it to the browser's history. */
// @spec WEB-ROUTE-003
function navigate(path) {
  if (path !== location.pathname + location.search) {
    history.pushState(null, '', path);
  }
  say('');
  load();
}

// @spec WEB-STATE-002
async function load() {
  show('checking');
  render(await askMe());
}

// Links to the page's own views change the view without reloading.
// @spec WEB-ROUTE-003
document.addEventListener('click', (event) => {
  const link = event.target instanceof Element ? event.target.closest('a[href]') : null;
  if (link === null || event.defaultPrevented || event.button !== 0
      || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || link.target) {
    return;
  }
  const url = new URL(link.href, location.href);
  if (url.origin === location.origin && isView(url.pathname)) {
    event.preventDefault();
    navigate(url.pathname + url.search);
  }
});

// Back and Forward show the view for the address they move to.
// @spec WEB-ROUTE-004
window.addEventListener('popstate', () => {
  say('');
  load();
});

$('sign-out').addEventListener('click', signOut);
$('try-again').addEventListener('click', tryAgain);
$('accept').addEventListener('click', acceptInvitation);
$('no-thanks').addEventListener('click', declineInvitation);
$('reset-link').addEventListener('click', resetLink);
setUpSharing($('friends'), () => personalLink);
setUpSharing($('new-invite'), () => newInviteLink);
$('record-deed').addEventListener('submit', recordDeed);
$('deed-with').addEventListener('change', () => {
  $('invitee-row').hidden = $('deed-with').value !== 'invitee';
});
setUpSharing($('invitation-own'), ownInvitationLink);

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

showOutcome();
load();
