<!--
Copyright (C) 2026 NickFury001
SPDX-License-Identifier: AGPL-3.0-or-later
-->

# Architecture

This document describes how JGMRPBot is structured so contributors can orient themselves quickly and add new features without fighting the existing design.

## High-level overview

JGMRPBot is a **JDA-based Discord bot** written in Java. It follows a lightweight **Model / View / Controller** separation:

- **Core** components (Models) provide shared infrastructure (config, database, Git info).
- **Views** format Discord embeds and messages.
- **Controllers** handle Discord events (slash commands, messages, etc.) and coordinate data access.
- **Main** sets up all the MVCs at startup.

The bot currently supports two kinds of feature modules:

| Type            | Interface | Purpose                   | Example           |
|-----------------|-----------|---------------------------|-------------------|
| Slash Commands  | `SlashCommandController` | User-invoked `/commands`  | `/about`, `/help` |
| Event Listeners | `EventListenerController` | Listen for Discord events | Bot-bait honeypot |

## Package structure

```text
com.gmrp.JGMRPBot
├── Main.java
├── BotConfig.java
├── core/
│   ├── databaseManager/
│   │   ├── DatabaseManager.java
│   │   ├── DatabaseManagerFactory.java
│   │   ├── DatabaseManagerSQLite.java
│   │   ├── DatabaseManagerPostgreSQL.java
│   │   └── DatabaseManagerOracle.java
│   ├── forceManager/
│   │   ├── Force.java
│   │   ├── ForceDelegate.java
│   │   └── ForceRepository.java
│   └── gitManager/
├── features/
│   ├── SlashCommandController.java
│   ├── EventListenerController.java
│   ├── aboutCommand/
│   ├── helpCommand/
│   ├── forcesCommand/
│   │   ├── ForcesCommandController.java
│   │   └── ForceEmbedView.java
│   └── moderation/botBait/
└── views/shared/BotEmbedBuilder.java
```

## Startup flow (`Main`)

1. `BotConfig.init()` – loads environment variables (token, DB settings, etc.).
2. Create `GitManager` and the selected `DatabaseManager` implementation.
   `Main` tests the database connection and installs a shutdown hook for cleanup.
3. Instantiate feature modules (controllers + views), including the force repository-backed command controller.
4. Register every controller as a JDA event listener.
5. Build the JDA instance and wait until it is ready.
6. Set the bot avatar URL on `BotEmbedBuilder` (used for consistent footers).
7. Clear this application's global commands and the configured guild's existing commands, then register the current `SlashCommandData` set on that guild. Other guilds and commands owned by separate Discord applications are not changed.

## Key components

### BotConfig

Singleton that reads configuration from environment variables:

| Variable | Purpose |
|----------|---------|
| `TOKEN` | Discord bot token |
| `DB_TYPE` | `sqlite` (default), `postgresql`, or `oracle` |
| `DB_SQLITE_PATH` | Path to the local SQLite file |
| `DB_USER` / `DB_PASSWORD` | PostgreSQL or Oracle credentials |
| `DB_CONNECT_STRING` | Oracle connection string |
| `DB_URL` | PostgreSQL JDBC URL |

Most runtime values that used to live in environment variables (owner ID, server ID, bait channel) are stored in the `CONFIG` table and queried at runtime. `/forces` authorization reads `CABINET_ROLE_ID`, `CARTO_ROLE_ID`, and `DEV_ROLE_ID`; the role synchronizer also reads `NATION_LEADER_ROLE_ID` and `DELEGATE_ROLE_ID`.

### Database access (`DatabaseManager`)

Provides a single entry point for database access:

- **`DatabaseManager`** – interface used by the rest of the app (`getConfigKey()`, `openConnection()`, `testConnection()`, `close()`). Repository callers own and close connections returned by `openConnection()`.
- **`DatabaseManagerOracle`**, **`DatabaseManagerPostgreSQL`**, and **`DatabaseManagerSQLite`** – concrete DB implementations.
- **`DatabaseManagerFactory.create()`** – picks the implementation from `DB_TYPE` (Oracle, PostgreSQL, or SQLite).

Oracle uses UCP pooling; PostgreSQL and SQLite open a connection per operation. `Main` currently logs a failed connectivity test but does not stop startup.

Callers depend only on the interface. That means that new interface methods must be added to the interface and implemented by the concrete implementations.

Schema and seed data live in `src/main/resources/db/`. Use `schema.sql` for SQLite, `schema-postgresql.sql` for PostgreSQL, and `schema-oracle.sql` for an existing Oracle schema. The matching seed scripts add configuration defaults without replacing existing keys. Schema application is a deployment/setup step; the bot does not run migrations at startup.

### Force registry

`core/forceManager/ForceRepository` is the JDBC data layer for `FORCES`, `DELEGATES`, `FORCE_TAGS`, and `TERRITORIES`. It performs multi-row changes in transactions and returns immutable `Force` data to the command layer. `FORCES` stores member count, invite information, and a Unix-epoch freeze-until value (`0` means not frozen). The database enforces unique acronyms, names, map colors, tags, territories, and delegate Discord IDs; delegate records also mark which member is the force leader.

`features/forcesCommand/ForcesCommandController` registers `/forces create`, `/forces delete`, `/forces view`, and the `/forces update` subcommands for force information, color, leadership, delegates, member count, invite information, freeze duration, tags, and territories. It checks that commands run in the configured server and applies Cabinet, Cartography, Developer, or force-member permissions before calling the repository. Developer staff can use every management command; force delegates can update their force's color, member count, and invite information. `ForceRoleSynchronizer` derives the global Delegate and Nation Leader Discord roles from `DELEGATES`, reconciles recorded force members at startup, and applies role changes after delegate/leader mutations. The database remains authoritative if Discord role updates fail. `ForceEmbedView` handles force listing and detail presentation. SAR parentage and change history are not represented in the schema and remain out of scope.

### Feature modules

#### Slash commands

Implement `SlashCommandController` (which extends JDA’s `EventListener`):

1. Provide `getCommandSetup()` – returns the `SlashCommandData` (name, description, options).
2. Override the appropriate JDA event method (usually `onSlashCommandInteraction`).
3. Guard on the command name so multiple listeners don’t fight each other.
4. Fetch any necessary data (DB, Git, etc.), build an embed via the View, and reply.

Controllers receive their dependencies (View, `DatabaseManager`, `GitManager`, …) via constructor injection.

#### Event loops / moderation

Implement `EventListenerController` (also an `EventListener`).  
These react to continuous events such as `MessageReceivedEvent`. The Bot-bait module is the current example: it watches a configured channel and bans accounts that post there (typical self-bot bait).

### Views & embeds

- Feature-specific views (e.g. `AboutEmbedView`) know how to format the data for that command.
- `BotEmbedBuilder` supplies the common styling (color, attribution footer with the bot avatar).
- Prefer creating embeds through the views rather than building them ad-hoc inside controllers.

## Adding a new slash command

1. Create a new package under `features/` (e.g. `features/pingCommand/`).
2. Add a `CommandController` that implements `SlashCommandController` and extends `ListenerAdapter`.
3. Add a corresponding `EmbedView` (or reuse `BotEmbedBuilder` directly for very simple replies).
4. In `Main`:
    - Instantiate the view and controller.
    - Add the controller to the `slashCommands` list.
5. Register any new database keys in the seed data if the command needs configuration.
6. Write unit tests under `src/test/java/...` following the existing patterns.
7. Run `mvn spotless:apply` and `mvn clean install` before opening a PR.

## Adding a new event-driven feature

1. Create a package under the appropriate category (e.g. `features/moderation/...`).
2. Implement `EventListenerController`.
3. Register the controller in the `eventListeners` list inside `Main`.
4. Follow the same testing and formatting rules as above.

## Design principles currently in use

- **Constructor injection** – Controllers receive their collaborators; they do not look them up statically (except for the BotConfig singleton, for now).
- **Thin controllers** – Business logic and Discord I/O stay in the controller; presentation stays in the view.
- **Database as source of truth for runtime config** – Owner, server, bait channel, etc. live in the `CONFIG` table rather than environment variables.
- **Surface startup problems** – Git initialization errors stop startup; a failed database connectivity check is currently logged and should be treated as an operational issue.
- **Consistent embeds** – All user-facing embeds go through the shared builder so styling stays uniform.

## Future considerations

As the bot grows, the following areas are likely candidates for further structure:

- A proper command registry / automatic discovery instead of manual lists in `Main`.
- Shared service layer for common database queries.
- More comprehensive test coverage (especially for event controllers).
- Clearer separation between “core” infrastructure and domain features.

---

When in doubt, look at the existing `/about` and Bot-bait modules – they represent the current preferred patterns.
