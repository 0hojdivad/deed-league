# CLAUDE.md — DeedLeague

Guidance for Claude (and Claude Code) when working in this repository.

## What this is

DeedLeague is a mobile-first social app for tracking good deeds and kindness between friends:
friend balances, group leaderboards and an achievement system. It follows on from an earlier
favour-tracking app, Brownie Points.

## Development method: Linked-Intent Development (LID) — mandatory

This project is spec-driven, using [LID](https://github.com/jszmajda/lid). Intent comes first and code follows from it.

- **Use the `linked-intent-dev` skill (`/linked-intent-dev`) for every code change**, bug fixes included. Follow the whole chain, from the design docs to the EARS specs, then the tests, then the code. Don't take shortcuts.
- If the LID plugins aren't installed, install them (see below). Without them, don't change any code until the intent docs say what the change should be.
- Durable project intent belongs in `docs/`, not in per-tool memory or chat.
- Use `/update-lid` to reconcile drift or refresh conventions, and `/arrow-maintenance` to keep `docs/arrows/` current.

### Layout

- `docs/high-level-design.md`: the high-level design, which is the root of the design tree
- `docs/intent/<node>/`: design docs for each node, each with a `<node>-specs.md` EARS spec file beside it
- `docs/decisions/`: project-level decisions. Decisions scoped to one node go in `docs/intent/<node>/decisions/`.
- `docs/arrows/`: `index.yaml` and the arrow docs for each segment

### Plugins

`.claude/settings.json` registers the `jszmajda-lid` marketplace and enables both plugins, so Claude Code offers to install them when you trust this folder. To install them by hand:

```
/plugin marketplace add jszmajda/lid
/plugin install linked-intent-dev@jszmajda-lid
/plugin install arrow-maintenance@jszmajda-lid
```

To start the project, run `/linked-intent-dev` and describe what to build. The workflow creates the high-level design and the specs as it goes.

## LID

- Mode: Full
- Version: 1.4.7

## Stack

See `docs/high-level-design.md` for the rationale behind these choices.

- **Backend:** Java 21 + Spring Boot, JSON API under `/api`, built with Gradle
- **Database:** PostgreSQL (Lightsail managed database)
- **Frontend:** vanilla JavaScript single-page app, served by Spring Boot from the same origin as the API
- **Authentication:** Facebook Login (Spring Security OAuth2 client); friendships are managed in-app
- **Hosting:** AWS Lightsail in `eu-west-2` (London): one instance running Caddy and the app, plus the managed database, declared in a CloudFormation template; CI/CD on GitHub Actions
- **DNS:** Fasthosts
- **Branding:** driven by environment variables (app name, colours and so on), so don't hard-code them

## Commands

Gradle via the wrapper (use `gradlew.bat` in PowerShell/cmd on Windows). These apply once the Gradle build exists.

```bash
./gradlew bootRun      # run locally
./gradlew test         # run tests
./gradlew build        # compile, test and package the jar
```

## Conventions

- **Mobile first:** design and test at phone widths (about 375px) before desktop.
- **Visual style:** mauve, orange and blue gradients, Pricedown/Anton display fonts, and dark frosted-glass cards. Keep new UI consistent with this.
- **Configuration:** secrets and settings come from environment variables. Never commit `.env`; keep `.env.example` up to date when adding a variable.
- **Database:** change the PostgreSQL schema only through versioned migrations, never by hand. Don't commit database dumps.
- **Small changes:** keep each change focused, and explain *why* in commit messages.

## Working rules for Claude

- Ask before adding new dependencies or changing the deployment setup (AWS Lightsail, CI, DNS).
- Run the tests (and lint, if configured) before saying a change is done.
- Don't read or print secrets (`.env` and the like).
- Writing large files with bash heredocs can truncate them at about 64KB, so use a script or the file tools instead.
