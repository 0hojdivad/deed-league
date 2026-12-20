// The web client's script. Designs: docs/intent/web-client/web-client-design.md and
// docs/intent/friends/friends-design.md (the friends and invitation views) and
// docs/intent/deeds/deeds-design.md (the deeds view and balances) and
// docs/intent/groups/groups-design.md (the groups and group views, group links, the spouse guide) and
// docs/intent/dashboard/dashboard-design.md (the dashboard on the signed-in home view).
//
// The page asks the server who is signed in (GET /api/me) and shows the view for its path: home at
// "/", deeds at "/deeds", friends at "/friends", groups at "/groups", a group at "/groups/<id>", and
// the invitation at "/join/<token>". It never guesses from local storage. Links between views change the address with the History API, without reloading.

const CONTAINERS = ['checking', 'signed-in', 'signed-out', 'unavailable', 'friends', 'deeds', 'groups', 'group', 'invitation'];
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

/**
 * Shows one container (a state or a view) and hides the others. Signed out at "/" is the landing
 * view, with the full-screen hero; everything else has the compact header.
 */
// @spec WEB-STATE-008, WEB-ROUTE-002, WEB-LAND-004, WEB-LAND-005
function show(container) {
  for (const c of CONTAINERS) {
    $(c).hidden = c !== container;
  }
  document.body.classList.toggle('landing', container === 'signed-out' && currentView() === 'home');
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
  if (path === '/groups') {
    return 'groups';
  }
  if (/^\/groups\/[^/]+$/.test(path)) {
    return 'group';
  }
  if (path.startsWith('/join/')) {
    return 'invitation';
  }
  return 'home';
}

/** Whether a same-site path is one of the page's views (and so needs no reload). */
function isView(path) {
  return path === '/' || path === '/friends' || path === '/deeds' || path === '/groups'
    || /^\/groups\/[^/]+$/.test(path) || path.startsWith('/join/');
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
// @spec WEB-STATE-003, WEB-STATE-004, WEB-STATE-005, WEB-ROUTE-002, FRND-UI-006, DEED-UI-008, GRP-UI-009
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
  } else if (view === 'groups') {
    show('groups');
    showGroups();
  } else if (view === 'group') {
    show('group');
    showGroup();
  } else {
    showPerson(answer.me);
    show('signed-in');
    showDashboard(true);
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
// When a view's request fails

/**
 * A view's filling failed. Unless the person has meanwhile moved to another view (then nothing
 * happens), ask GET /api/me once: signed out or unavailable show that state; still signed in keeps
 * the view as it is and says so, without filling it again by itself.
 */
// @spec WEB-FAIL-001, WEB-FAIL-002, WEB-FAIL-003, WEB-FAIL-004
async function viewFailed(path) {
  if (location.pathname !== path) {
    return;
  }
  const answer = await askMe();
  if (location.pathname !== path) {
    return;
  }
  if (answer.state === 'signed-in') {
    me = answer.me;
    say(SOMETHING_FAILED);
  } else {
    render(answer);
  }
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
// @spec FRND-UI-001, FRND-UI-003, FRND-UI-004, WEB-FAIL-001, WEB-FAIL-004
async function showFriends() {
  const path = location.pathname;
  const [friendsR, requestsR, suggestionsR, linkR, balancesR] = await Promise.all([
    api('GET', '/api/friends'), api('GET', '/api/friend-requests'),
    api('GET', '/api/suggestions'), api('GET', '/api/invite-link'), api('GET', '/api/balances')]);
  if (location.pathname !== path) {
    return;
  }
  if ([friendsR, requestsR, suggestionsR, linkR, balancesR].some((r) => r === null || r.status !== 200)) {
    await viewFailed(path);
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

/** The person's spouse-group partner's ID, from GET /api/spouse when the deeds view last opened. */
let partnerId = null;

/** A fresh copy of the points guide: the spouse guide for the person's partner, the friends guide otherwise. */
// @spec DEED-GUIDE-001, DEED-GUIDE-002
function pointsGuide(otherId) {
  const which = otherId !== undefined && otherId !== null && otherId === partnerId ? 'spouse-guide' : 'points-guide';
  return $(which).content.firstElementChild.cloneNode(true);
}

/** Shows beside the form's points the guide for the person chosen. */
// @spec DEED-GUIDE-001, DEED-GUIDE-002, DEED-GUIDE-003
function showFormGuide() {
  const value = $('deed-with').value;
  const guide = pointsGuide(/^\d+$/.test(value) ? Number(value) : null);
  const old = $('record-deed').querySelector('.points-guide');
  if (old) {
    old.replaceWith(guide);
  } else {
    $('new-points').parentElement.after(guide);
  }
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
// @spec DEED-UI-003, DEED-GUIDE-001, DEED-GUIDE-002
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
    () => deedAct('POST', `/api/deeds/${d.id}/points`, { points: Number(input.value) })), pointsGuide(d.with ? d.with.id : null));
  li.append(editor);
  input.focus();
}

/** Fills the deeds view: the form's friends, and the three lists. */
// @spec DEED-UI-001, DEED-UI-003, DEED-UI-004, DEED-UI-005, WEB-FAIL-001, WEB-FAIL-004
async function showDeeds() {
  const path = location.pathname;
  const [friendsR, deedsR, spouseR] = await Promise.all([api('GET', '/api/friends'), api('GET', '/api/deeds'),
    api('GET', '/api/spouse')]);
  if (location.pathname !== path) {
    return;
  }
  if ([friendsR, deedsR, spouseR].some((r) => r === null || r.status !== 200)) {
    await viewFailed(path);
    return;
  }
  const friends = await json(friendsR);
  const deeds = await json(deedsR);
  const spouse = await json(spouseR);
  partnerId = spouse && spouse.partner ? spouse.partner.id : null;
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
  showFormGuide();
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
// The groups view and a group's view

const RANGES = [['all', 'All time', null], ['year', 'Last year', 364], ['month', 'Last month', 29], ['week', 'Last week', 6]];

/** The group shown in the group view, and the range chosen for its leaderboard. */
let currentGroup = null;
let groupRange = 'all';
let groupLink = null;

/** A button that is disabled while its action runs. */
function actionButton(className, label, action) {
  return deedButton(className, label, action);
}

/** A spouse group is named by its two partners. */
function groupLabel(g) {
  return g.type === 'spouse' ? `${me.displayName} & ${g.partner ? g.partner.displayName : ''}` : g.name;
}

/** Runs a groups API call, redraws the groups view, and says when it failed. */
async function groupsAct(method, path, body) {
  const response = await api(method, path, body);
  if (response === null || response.status >= 400) {
    say(SOMETHING_FAILED);
  } else {
    say('');
  }
  await showGroups();
  return response;
}

/** Fills the groups view: groups, invitations, proposals, and the forms. */
// @spec GRP-UI-001, GRP-UI-002, GRP-UI-008, WEB-FAIL-001, WEB-FAIL-004
async function showGroups() {
  const path = location.pathname;
  const [groupsR, friendsR] = await Promise.all([api('GET', '/api/groups'), api('GET', '/api/friends')]);
  if (location.pathname !== path) {
    return;
  }
  if ([groupsR, friendsR].some((r) => r === null || r.status !== 200)) {
    await viewFailed(path);
    return;
  }
  const all = await json(groupsR);
  const friends = await json(friendsR);

  $('group-list').replaceChildren(...all.groups.map((g) => {
    const li = element('li');
    li.setAttribute('data-group-id', String(g.id));
    const a = element('a', 'person-name', groupLabel(g));
    a.href = `/groups/${g.id}`;
    li.append(a, element('span', 'person-detail',
      g.type === 'spouse' ? 'Spouse group' : `${g.memberCount} member${g.memberCount === 1 ? '' : 's'}`));
    return li;
  }));
  $('no-groups').hidden = all.groups.length > 0;

  $('group-invitations').replaceChildren(...all.invitations.map((inv) => {
    const li = element('li');
    li.setAttribute('data-invitation-id', String(inv.id));
    li.append(element('span', 'person-name', `${inv.from.displayName} invited you to join ${inv.group.name}.`));
    const actions = element('span', 'person-actions');
    actions.append(
      actionButton('accept', 'Accept', () => groupsAct('POST', `/api/group-invitations/${inv.id}/accept`)),
      actionButton('decline secondary', 'Decline', () => groupsAct('POST', `/api/group-invitations/${inv.id}/decline`)));
    li.append(actions);
    return li;
  }));

  const proposal = (p, text, buttons) => {
    const li = element('li');
    li.setAttribute('data-proposal-id', String(p.id));
    li.append(element('span', 'person-name', text));
    const actions = element('span', 'person-actions');
    actions.append(...buttons);
    li.append(actions);
    return li;
  };
  $('spouse-proposals').replaceChildren(
    ...all.proposals.incoming.map((p) => proposal(p, `${p.with.displayName} wants to start a spouse group with you.`, [
      actionButton('accept', 'Accept', () => groupsAct('POST', `/api/spouse-proposals/${p.id}/accept`)),
      actionButton('decline secondary', 'Decline', () => groupsAct('POST', `/api/spouse-proposals/${p.id}/decline`))])),
    ...all.proposals.outgoing.map((p) => proposal(p, `Waiting for ${p.with.displayName} to answer your spouse group proposal.`, [
      actionButton('cancel secondary', 'Cancel', () => groupsAct('DELETE', `/api/spouse-proposals/${p.id}`))])));
  $('no-group-invitations').hidden = all.invitations.length + all.proposals.incoming.length + all.proposals.outgoing.length > 0;

  const paired = all.groups.some((g) => g.type === 'spouse');
  $('propose-spouse').hidden = paired || all.proposals.outgoing.length > 0;
  $('spouse-friend').replaceChildren(...friends.map((f) => {
    const o = element('option', '', f.displayName);
    o.value = String(f.id);
    return o;
  }));
}

/** Creates a friends group with the name in the form. */
// @spec GRP-UI-001
async function createGroup(event) {
  event.preventDefault();
  const response = await api('POST', '/api/groups', { name: $('new-group-name').value });
  const body = response === null ? null : await json(response);
  if (response !== null && response.status === 201) {
    $('new-group-name').value = '';
    say('');
  } else if (body && body.error === 'invalid_group') {
    say('Please give the group a name of up to 40 characters.');
  } else if (body && body.error === 'too_many_groups') {
    say("You're in 20 groups already. Leave one to start another.");
  } else {
    say(SOMETHING_FAILED);
  }
  await showGroups();
}

/** Proposes a spouse group to the friend chosen. */
// @spec GRP-UI-001
async function proposeSpouse(event) {
  event.preventDefault();
  const value = $('spouse-friend').value;
  if (value === '') {
    return;
  }
  await groupsAct('POST', '/api/spouse-proposals', { friendId: Number(value) });
}

/** The ID in a /groups/<id> address, or null when it is not a number. */
function groupIdFromPath() {
  const raw = location.pathname.slice('/groups/'.length);
  return /^\d{1,18}$/.test(raw) ? raw : null;
}

/** The day {@code n} days before today in the browser's time zone, as YYYY-MM-DD. */
// @spec GRP-UI-004
function daysBefore(n) {
  const d = new Date();
  d.setDate(d.getDate() - n);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function showGroupNotFound() {
  $('group-found').hidden = true;
  $('group-not-found').hidden = false;
}

/** Fills a group's view: a friends group's leaderboard and members, or a spouse group's balance. */
// @spec GRP-UI-003, GRP-UI-005, GRP-UI-006, GRP-UI-008, GRP-UI-010
async function showGroup() {
  const id = groupIdFromPath();
  if (currentGroup === null || String(currentGroup.id) !== id) {
    groupRange = 'all';
  }
  if (id === null) {
    showGroupNotFound();
    return;
  }
  const path = location.pathname;
  const response = await api('GET', `/api/groups/${id}`);
  if (location.pathname !== path) {
    return;
  }
  if (response !== null && response.status === 404) {
    currentGroup = null;
    showGroupNotFound();
    return;
  }
  if (response === null || response.status !== 200) {
    await viewFailed(path);
    return;
  }
  const g = await json(response);
  currentGroup = g;
  $('group-not-found').hidden = true;
  $('group-found').hidden = false;
  $('rename-row').hidden = true;
  const spouse = g.type === 'spouse';
  $('friends-group-view').hidden = spouse;
  $('spouse-view').hidden = !spouse;
  $('owner-rename').hidden = !g.iAmOwner;
  $('group-link-box').hidden = !g.iAmOwner;
  const filled = spouse ? await showSpouseGroup(g) : await showFriendsGroup(g);
  if (!filled) {
    await viewFailed(path);
  }
}

/** A spouse group: the two partners, the balance between them, and the spouse guide; false if a request failed. */
// @spec GRP-UI-006, WEB-FAIL-001
async function showSpouseGroup(g) {
  const partner = g.members.find((m) => m.id !== me.id);
  $('group-name').textContent = 'Spouse group';
  $('range-picker').replaceChildren();
  $('partners').textContent = `${me.displayName} & ${partner ? partner.displayName : ''}`;
  const balancesR = await api('GET', '/api/balances');
  if (balancesR === null || balancesR.status !== 200) {
    return false;
  }
  const balances = await json(balancesR);
  const balance = partner ? balances.find((b) => b.friend.id === partner.id) : null;
  $('spouse-balance').textContent = partner ? balanceText(partner, balance) : '';
  const old = $('spouse-view').querySelector('.points-guide');
  const guide = $('spouse-guide').content.firstElementChild.cloneNode(true);
  if (old) {
    old.replaceWith(guide);
  } else {
    $('spouse-view').append(guide);
  }
  return true;
}

/**
 * A friends group: range picker, leaderboard, members, inviting, suggestions, and the owner's
 * controls; false, leaving the rest as it was, if any of its requests failed.
 */
// @spec GRP-UI-003, GRP-UI-005, WEB-FAIL-001, WEB-FAIL-003
async function showFriendsGroup(g) {
  $('group-name').textContent = g.name;
  $('range-picker').replaceChildren(...RANGES.map(([key, label]) => {
    const b = element('button', 'range secondary', label);
    b.type = 'button';
    b.setAttribute('data-range', key);
    b.setAttribute('aria-pressed', String(key === groupRange));
    b.onclick = () => {
      groupRange = key;
      for (const other of $('range-picker').querySelectorAll('.range')) {
        other.setAttribute('aria-pressed', String(other.getAttribute('data-range') === key));
      }
      const path = location.pathname;
      showLeaderboard(g.id).then((ok) => {
        if (!ok) {
          viewFailed(path);
        }
      });
    };
    return b;
  }));
  const requests = [api('GET', '/api/friends'), api('GET', `/api/groups/${g.id}/suggestions`)];
  if (g.iAmOwner) {
    requests.push(api('GET', `/api/groups/${g.id}/invite-link`));
  }
  const [friendsR, suggestionsR, linkR] = await Promise.all(requests);
  const boardShown = await showLeaderboard(g.id);
  const ok = (r) => r !== null && r.status === 200;
  if (!boardShown || !ok(friendsR) || !ok(suggestionsR) || (g.iAmOwner && !ok(linkR))) {
    return false;
  }
  const friends = await json(friendsR);
  const suggestions = await json(suggestionsR);

  const memberIds = new Set(g.members.map((m) => m.id));
  $('members').replaceChildren(...g.members.map((m) => personItem(m, 'data-user-id', m.id,
    g.iAmOwner && m.id !== me.id ? [['remove secondary', 'Remove', async () => {
      if (confirm(`Remove ${m.displayName} from ${g.name}?`)) {
        await groupAct('DELETE', `/api/groups/${g.id}/members/${m.id}`);
      }
    }]] : [], m.id === g.owner.id ? 'owner' : undefined)));

  const choose = element('option', '', 'Choose a friend…');
  choose.value = '';
  $('invite-friend').replaceChildren(choose, ...friends.filter((f) => !memberIds.has(f.id)).map((f) => {
    const o = element('option', '', f.displayName);
    o.value = String(f.id);
    return o;
  }));

  $('group-suggestions').replaceChildren(...suggestions.map((s) => personItem(s, 'data-user-id', s.id, [
    ['invite', 'Invite', () => inviteToGroup(s)],
    ['dismiss secondary', 'Dismiss', () => groupAct('POST', `/api/groups/${g.id}/suggestions/${s.id}/dismiss`)],
  ], `friends with ${s.memberFriends} members`)));

  groupLink = linkR && linkR.status === 200 ? { ...(await json(linkR)), title: g.name, message: '' } : null;
  $('group-link').textContent = groupLink ? groupLink.url : '';
  return true;
}

/** The leaderboard for the range chosen, all time asking with no {@code from}; false if its request failed. */
// @spec GRP-UI-003, GRP-UI-004
async function showLeaderboard(groupId) {
  const days = RANGES.find(([key]) => key === groupRange)[2];
  const query = days === null ? '' : `?from=${daysBefore(days)}`;
  const response = await api('GET', `/api/groups/${groupId}/leaderboard${query}`);
  if (response === null || response.status !== 200) {
    return false;
  }
  const rows = await json(response);
  $('leaderboard').replaceChildren(...rows.map((row) => {
    const li = element('li');
    li.setAttribute('data-user-id', String(row.member.id));
    const img = element('img', 'board-picture');
    img.alt = '';
    img.width = 32;
    img.height = 32;
    if (typeof row.member.pictureUrl === 'string' && row.member.pictureUrl !== '') {
      img.src = row.member.pictureUrl;
      img.onerror = () => {
        img.style.visibility = 'hidden';
      };
    }
    li.append(element('span', 'rank', String(row.rank)), img, element('span', 'name', row.member.displayName),
      element('span', 'points', `${row.points} point${row.points === 1 ? '' : 's'}`),
      element('span', 'deeds', `${row.deeds} deed${row.deeds === 1 ? '' : 's'}`));
    return li;
  }));
  return true;
}

/** Runs a call on the group shown, then redraws it; failures say so. */
async function groupAct(method, path, body) {
  const response = await api(method, path, body);
  if (response === null || response.status >= 400) {
    say(SOMETHING_FAILED);
  }
  await showGroup();
  return response;
}

/** Invites a friend to the group shown, saying the outcome. */
// @spec GRP-UI-003, GRP-UI-011
async function inviteToGroup(friend) {
  const response = await api('POST', `/api/groups/${currentGroup.id}/invitations`, { userId: friend.id });
  const body = response === null ? null : await json(response);
  if (response !== null && (response.status === 201 || response.status === 200)) {
    say(`Invitation sent to ${friend.displayName}.`);
  } else if (body && body.error === 'not_invitable') {
    say(`${friend.displayName} can't be invited to this group.`);
  } else if (body && body.error === 'already_member') {
    say(`${friend.displayName} is already in this group.`);
  } else {
    say(SOMETHING_FAILED);
  }
  await showGroup();
}

async function inviteChosenFriend() {
  const select = $('invite-friend');
  if (select.value === '') {
    return;
  }
  const option = select.options[select.selectedIndex];
  await inviteToGroup({ id: Number(select.value), displayName: option.textContent });
}

/** Leaves the group shown, after confirming, and goes back to the groups view. */
// @spec GRP-UI-007
async function leaveGroup() {
  const g = currentGroup;
  if (g === null) {
    return;
  }
  const partner = g.type === 'spouse' ? g.members.find((m) => m.id !== me.id) : null;
  const question = g.type === 'spouse'
    ? `Leave your spouse group with ${partner ? partner.displayName : ''}? It ends for both of you.`
    : `Leave ${g.name}?`;
  if (!confirm(question)) {
    return;
  }
  const response = await api('DELETE', `/api/groups/${g.id}/members/${me.id}`);
  if (response !== null && response.status === 204) {
    navigate('/groups');
  } else {
    say(SOMETHING_FAILED);
  }
}

/** Resets the group link, after confirming. */
// @spec GRP-UI-007
async function resetGroupLink() {
  if (currentGroup !== null && confirm('Make a new link? The current link will stop working.')) {
    await groupAct('POST', `/api/groups/${currentGroup.id}/invite-link/reset`);
  }
}

/** Renames the group shown with the name typed. */
// @spec GRP-UI-005
async function saveGroupName() {
  const response = await api('PATCH', `/api/groups/${currentGroup.id}`, { name: $('rename-input').value });
  const body = response === null ? null : await json(response);
  if (response !== null && response.status === 200) {
    say('');
  } else if (body && body.error === 'invalid_group') {
    say('Please give the group a name of up to 40 characters.');
  } else {
    say(SOMETHING_FAILED);
  }
  await showGroup();
}

// ---------------------------------------------------------------------------------------------
// The dashboard (docs/intent/dashboard/dashboard-design.md)

const SVG_NS = 'http://www.w3.org/2000/svg';
const DASH_DAYS = { all: null, year: 364, month: 29, week: 6 };
const ANIMATION_MS = 800;

/** The range chosen on the dashboard, and a counter so a slow answer never overwrites a newer one. */
let dashRange = 'all';
let dashRequest = 0;

function svg(tag, attributes) {
  const e = document.createElementNS(SVG_NS, tag);
  for (const [k, v] of Object.entries(attributes || {})) {
    e.setAttribute(k, String(v));
  }
  return e;
}

/** Whether the browser asks for reduced motion, in which case charts appear at once. */
// @spec DASH-UI-012
function reducedMotion() {
  return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

function animate(element, keyframes) {
  if (!reducedMotion()) {
    element.animate(keyframes, { duration: ANIMATION_MS, easing: 'ease-out' });
  }
}

/** Two figures' shares of a ring out of 100, rounded to two places. */
function shares(a, b) {
  const total = a + b;
  if (total === 0) {
    return [0, 0];
  }
  const first = Math.round((a / total) * 10000) / 100;
  return [first, Math.round((100 - first) * 100) / 100];
}

/**
 * Draws a donut in {@code figure}: a ring split into a first arc (the brand's secondary colour) and a
 * second arc (its accent colour) in proportion, a label in the middle, and a text alternative.
 */
// @spec DASH-UI-004, DASH-UI-005, DASH-UI-006, DASH-UI-011, DASH-UI-012, DASH-UI-016
function drawDonut(figure, first, second, label, alternative) {
  for (const old of figure.querySelectorAll('svg, .donut-label')) {
    old.remove();
  }
  const [a, b] = shares(first, second);
  const ring = svg('svg', { viewBox: '0 0 120 120', role: 'img', 'aria-label': alternative });
  const circle = (className, share, offset) => svg('circle', {
    class: className, cx: 60, cy: 60, r: 48, fill: 'none', 'stroke-width': 16, pathLength: 100,
    'stroke-dasharray': `${share} ${100 - share}`, 'stroke-dashoffset': offset, transform: 'rotate(-90 60 60)',
  });
  const track = svg('circle', { class: 'track', cx: 60, cy: 60, r: 48, fill: 'none', 'stroke-width': 16 });
  const given = circle('given', a, 0);
  const received = circle('received', b, -a);
  ring.append(track, given, received);
  const middle = element('span', 'donut-label', first + second === 0 ? 'No deeds yet' : label);
  figure.prepend(ring, middle);
  animate(given, [{ strokeDasharray: '0 100' }, { strokeDasharray: `${a} ${100 - a}` }]);
  animate(received, [{ strokeDasharray: '0 100', strokeDashoffset: '0' },
    { strokeDasharray: `${b} ${100 - b}`, strokeDashoffset: String(-a) }]);
}

/** Whole days from one YYYY-MM-DD day to another. */
function daysBetween(from, to) {
  const [y1, m1, d1] = from.split('-').map(Number);
  const [y2, m2, d2] = to.split('-').map(Number);
  return Math.round((Date.UTC(y2, m2 - 1, d2) - Date.UTC(y1, m1 - 1, d1)) / 86_400_000);
}

/**
 * The running balance: from zero at the range's first day through each entry and on, flat, to today,
 * with a dashed zero line and the first day and today labelled. An empty line is flat, unlabelled.
 */
// @spec DASH-UI-007, DASH-UI-008, DASH-UI-011, DASH-UI-012
function drawLine(spouse, firstDay, alternative) {
  const width = 300;
  const height = 120;
  const left = 8;
  const right = width - 8;
  const zero = 54;
  const chart = svg('svg', { id: 'balance-line', viewBox: `0 0 ${width} ${height}`, role: 'img', 'aria-label': alternative });
  chart.append(svg('line', { class: 'zero', x1: left, x2: right, y1: zero, y2: zero, 'stroke-dasharray': '4 4' }));
  const line = spouse.line;
  const empty = line.length === 0;
  let points;
  if (empty) {
    points = [[left, zero], [right, zero]];
  } else {
    const start = firstDay ?? line[0].day;
    const today = localToday();
    const span = Math.max(1, daysBetween(start, today));
    const biggest = Math.max(1, ...line.map((e) => Math.abs(e.balance)));
    const x = (day) => left + (Math.min(span, Math.max(0, daysBetween(start, day))) / span) * (right - left);
    const y = (balance) => zero - (balance / biggest) * 42;
    points = [[x(start), zero], ...line.map((e) => [x(e.day), y(e.balance)]), [right, y(line[line.length - 1].balance)]];
    const first = svg('text', { class: 'first-day', x: left, y: height - 6 });
    first.textContent = start;
    const last = svg('text', { class: 'last-day', x: right, y: height - 6, 'text-anchor': 'end' });
    last.textContent = today;
    chart.append(first, last);
  }
  const polyline = svg('polyline', {
    class: 'balance', fill: 'none', points: points.map(([px, py]) => `${px.toFixed(1)},${py.toFixed(1)}`).join(' '),
    pathLength: 100,
  });
  chart.append(polyline);
  $('balance-line-box').replaceChildren(chart);
  $('line-empty').hidden = !empty;
  animate(polyline, [{ strokeDasharray: '0 100' }, { strokeDasharray: '100 0' }]);
}

/** One leaderboard row on a group card: rank, picture (when it loads), name and points. */
function boardRow(row) {
  const li = element('li', 'board-row');
  li.setAttribute('data-user-id', String(row.member.id));
  li.append(element('span', 'rank', String(row.rank)));
  if (typeof row.member.pictureUrl === 'string' && row.member.pictureUrl !== '') {
    const img = element('img', 'board-picture');
    img.alt = '';
    img.width = 28;
    img.height = 28;
    img.onerror = () => img.remove();
    img.src = row.member.pictureUrl;
    li.append(img);
  }
  li.append(element('span', 'name', row.member.displayName),
    element('span', 'points', `${row.points} point${row.points === 1 ? '' : 's'}`));
  return li;
}

/** A group card: the name linking to the group, its first three rows, and the person's own row after a gap. */
// @spec DASH-UI-009, DASH-UI-014
function groupCard(g) {
  const li = element('li');
  li.setAttribute('data-group-id', String(g.id));
  const link = element('a', 'group-link', g.name);
  link.href = `/groups/${g.id}`;
  const rows = element('ol', 'board-rows');
  rows.append(...g.top.map(boardRow));
  if (g.me) {
    const gap = element('li', 'gap', '…');
    gap.setAttribute('aria-hidden', 'true');
    rows.append(gap, boardRow(g.me));
  }
  li.append(link, rows);
  return li;
}

/** Fills the dashboard for the range chosen; {@code reset} chooses All time, as when the dashboard opens. */
// @spec DASH-UI-001, DASH-UI-002, DASH-UI-003, DASH-UI-015, ACH-UI-005
async function showDashboard(reset) {
  if (reset) {
    dashRange = 'all';
    showAchievements();
  }
  for (const b of document.querySelectorAll('#dash-range .dash-range')) {
    b.setAttribute('aria-pressed', String(b.getAttribute('data-range') === dashRange));
  }
  const days = DASH_DAYS[dashRange];
  const firstDay = days === null ? null : daysBefore(days);
  const ticket = ++dashRequest;
  const response = await api('GET', `/api/dashboard${firstDay === null ? '' : `?from=${firstDay}`}`);
  if (ticket !== dashRequest || $('signed-in').hidden) {
    return;
  }
  const d = response !== null && response.status === 200 ? await json(response) : null;
  if (d === null || typeof d !== 'object') {
    say(SOMETHING_FAILED);
    return;
  }
  const t = d.totals;
  drawDonut($('points-donut'), t.pointsGiven, t.pointsReceived, `${t.pointsGiven} given · ${t.pointsReceived} received`,
    `Points: ${t.pointsGiven} given, ${t.pointsReceived} received`);
  drawDonut($('deeds-donut'), t.deedsGiven, t.deedsReceived, `${t.deedsGiven} given · ${t.deedsReceived} received`,
    `Deeds: ${t.deedsGiven} given, ${t.deedsReceived} received`);

  const s = d.spouse;
  $('spouse-section').hidden = s === null;
  if (s !== null) {
    const name = s.partner.displayName;
    const wording = balanceText(s.partner, s);
    $('spouse-name').textContent = name;
    drawDonut($('spouse-donut'), s.mine, s.theirs, `${s.mine} you · ${s.theirs} ${name}`,
      `Points with ${name}: you ${s.mine}, ${name} ${s.theirs}`);
    $('spouse-balance-text').textContent = wording;
    drawLine(s, firstDay, `Running balance with ${name}: ${wording}`);
  }

  $('dash-groups').replaceChildren(...d.groups.map(groupCard));
  $('no-dash-groups').hidden = d.groups.length > 0;
}

function chooseDashRange(event) {
  dashRange = event.currentTarget.getAttribute('data-range');
  say('');
  showDashboard(false);
}

// ---------------------------------------------------------------------------------------------
// Achievements on the dashboard (docs/intent/achievements/achievements-design.md)

const PROGRESS_UNITS = {
  'helping-hand': 'points', 'good-egg': 'points', legend: 'points',
  regular: 'deeds', stalwart: 'deeds', centurion: 'deeds',
  'on-a-roll': 'weeks', unstoppable: 'weeks', 'spreading-kindness': 'people', sweethearts: 'deeds',
};

/** The day an instant falls on in the browser's time zone, as YYYY-MM-DD. */
function localDay(instant) {
  const d = new Date(instant);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** One achievement tile: emoji (hidden from screen readers), name, description, and when earned or how close. */
// @spec ACH-UI-002, ACH-UI-003, ACH-UI-007
function achievementTile(a) {
  const li = element('li', a.earnedAt ? 'achievement' : 'achievement locked');
  li.setAttribute('data-key', a.key);
  const emoji = element('span', 'emoji', a.emoji);
  emoji.setAttribute('aria-hidden', 'true');
  li.append(emoji, element('span', 'name', a.name), element('span', 'description', a.description));
  if (a.earnedAt) {
    li.append(element('span', 'earned', `Earned ${localDay(a.earnedAt)}`));
    if (a.new) {
      li.append(element('span', 'new', 'New!'));
    }
  } else if (a.progress) {
    li.append(element('span', 'progress', `${a.progress.current} of ${a.progress.target} ${PROGRESS_UNITS[a.key]}`));
  }
  return li;
}

/** Fills the achievements section, then tells the app which new ones were shown. */
// @spec ACH-UI-001, ACH-UI-004, ACH-UI-006
async function showAchievements() {
  const response = await api('GET', '/api/achievements');
  if ($('signed-in').hidden) {
    return;
  }
  const list = response !== null && response.status === 200 ? await json(response) : null;
  $('achievements-error').hidden = Array.isArray(list);
  if (!Array.isArray(list)) {
    $('achievements').replaceChildren();
    $('achievements-heading').textContent = 'Achievements';
    return;
  }
  const earned = list.filter((a) => a.earnedAt).length;
  $('achievements-heading').textContent = `Achievements · ${earned} of ${list.length}`;
  $('achievements').replaceChildren(...list.map(achievementTile));
  const shownNew = list.filter((a) => a.new).map((a) => a.key);
  if (shownNew.length > 0) {
    await api('POST', '/api/achievements/seen', { keys: shownNew });
  }
}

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
  'invitation-done', 'invitation-own', 'invitation-friends', 'invitation-gone', 'deed-description', 'inviter-picture',
  'invitation-group-name', 'invitation-member'];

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
// @spec GRP-LINK-011, GRP-LINK-012, GRP-LINK-013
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
  const group = invitation.kind === 'group' ? invitation.group : null;
  if (group) {
    $('invitation-group-name').textContent = group.name;
    parts.push('invitation-group-name');
  }
  $('invitation-sign-in').textContent = group ? 'Sign in with Facebook to join' : 'Sign in with Facebook to accept';
  $('accept').hidden = group !== null;
  $('join').hidden = group === null;

  if (me === null) {
    $('invitation-sign-in').href = '/oauth2/authorization/facebook?return=' + encodeURIComponent(location.pathname);
    if (DEV_SIGN_IN !== null) {
      $('invitation-dev-sign-in').href = DEV_SIGN_IN + '?return=' + encodeURIComponent(location.pathname);
      parts.push('invitation-dev-sign-in');
    }
    showParts(...parts, 'invitation-sign-in');
  } else if (group && await isMember(group.id)) {
    showMember(group);
  } else if (group) {
    showParts(...parts, 'invitation-actions');
  } else if (me.id === inviter.id) {
    showParts(...parts, 'invitation-own');
  } else if (invitation.kind === 'personal' && await isFriend(inviter.id)) {
    $('invitation-friends').textContent = `You and ${inviter.displayName} are already friends.`;
    showParts('invitation-friends');
  } else {
    showParts(...parts, 'invitation-actions');
  }
}

async function isMember(groupId) {
  const response = await api('GET', `/api/groups/${groupId}`);
  return response !== null && response.status === 200;
}

function showMember(group) {
  $('invitation-member-text').textContent = `You're already in ${group.name}.`;
  $('invitation-member-link').href = `/groups/${group.id}`;
  showParts('invitation-member');
}

/** Join: become a member of the group, and go to it; a refusal says why. */
// @spec GRP-LINK-012, GRP-LINK-014, GRP-LINK-015
async function joinGroup() {
  const button = $('join');
  button.disabled = true;
  try {
    const response = await api('POST', `/api/invitations/${encodeURIComponent(invitationToken())}/accept`);
    const body = response === null ? null : await json(response);
    const group = invitation.group;
    if (response !== null && response.status === 200) {
      navigate(`/groups/${group.id}`);
    } else if (response !== null && response.status === 410) {
      showParts('invitation-gone');
    } else if (body && body.error === 'already_member') {
      showMember(group);
    } else if (body && body.error === 'group_full') {
      say(`${group.name} is full.`);
    } else if (body && body.error === 'too_many_groups') {
      say(`You're in 20 groups already. Leave one to join ${group.name}.`);
    } else {
      say(SOMETHING_FAILED);
    }
  } finally {
    button.disabled = false;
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
$('join').addEventListener('click', joinGroup);
$('no-thanks').addEventListener('click', declineInvitation);
$('reset-link').addEventListener('click', resetLink);
setUpSharing($('friends'), () => personalLink);
setUpSharing($('new-invite'), () => newInviteLink);
$('record-deed').addEventListener('submit', recordDeed);
$('deed-with').addEventListener('change', () => {
  $('invitee-row').hidden = $('deed-with').value !== 'invitee';
  showFormGuide();
});
setUpSharing($('invitation-own'), ownInvitationLink);
$('new-group').addEventListener('submit', createGroup);
$('propose-spouse').addEventListener('submit', proposeSpouse);
$('send-invite').addEventListener('click', inviteChosenFriend);
$('leave-group').addEventListener('click', leaveGroup);
$('reset-group-link').addEventListener('click', resetGroupLink);
$('rename-group').addEventListener('click', () => {
  $('rename-input').value = currentGroup ? currentGroup.name : '';
  $('rename-row').hidden = false;
  $('rename-input').focus();
});
$('save-name').addEventListener('click', saveGroupName);
for (const b of document.querySelectorAll('#dash-range .dash-range')) {
  b.addEventListener('click', chooseDashRange);
}
setUpSharing($('group-link-box'), () => groupLink);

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
