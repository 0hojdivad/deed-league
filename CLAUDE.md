# CLAUDE.md — DeedLeague

Guidance for Claude (and Claude Code) when working in this repository.

## What this is

DeedLeague is a mobile-first social app for tracking good deeds and kindness between friends:
friend balances, group leaderboards and an achievement system. It follows on from an earlier
favour-tracking app, Brownie Points.

## Stack

- **Backend:** Node.js + Express, SQLite for storage
- **Frontend:** vanilla JavaScript single-page app (a React sandbox variant may live alongside it)
- **Hosting:** Render, with CI on GitHub Actions
- **DNS:** Fasthosts
- **Branding:** driven by environment variables (app name, colours and so on), so don't hard-code them

## Commands

> Update these once the project's `package.json` is in place.

```bash
npm install        # install dependencies
npm run dev        # run locally with reload
npm start          # run in production mode
npm test           # run tests
```

## Conventions

- **Mobile first:** design and test at phone widths (about 375px) before desktop.
- **Visual style:** mauve, orange and blue gradients, Pricedown/Anton display fonts, and dark frosted-glass cards. Keep new UI consistent with this.
- **Configuration:** secrets and settings come from environment variables. Never commit `.env`; keep `.env.example` up to date when adding a variable.
- **Database:** change the SQLite schema through migrations or setup scripts, never by hand-editing the `.db` file. Don't commit database files.
- **Small changes:** keep each change focused, and explain *why* in commit messages.

## Working rules for Claude

- Ask before adding new dependencies or changing the deployment setup (Render, CI, DNS).
- Run the tests (and lint, if configured) before saying a change is done.
- Don't read or print secrets (`.env` and the like).
- Writing large files with bash heredocs can truncate them at about 64KB, so use a script or the file tools instead.
