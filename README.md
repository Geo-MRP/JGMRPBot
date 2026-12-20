<!--
Copyright (C) 2026 NickFury001
SPDX-License-Identifier: AGPL-3.0-or-later
-->
<h1 align="center">Java GeoFS Military Roleplay Bot</h1>

<p align="center">
  <img src="./src/main/resources/assets/images/logo.png" width=30% height=30% />
</p>

<p align="center">
  An open-source Java port of the original closed-source python-based GMRP Discord Bot.
</p>

<p align="center">
  <a href="https://github.com/Geo-MRP/JGMRPBot/actions"><img src="https://img.shields.io/github/actions/workflow/status/Geo-MRP/JGMRPBot/ci.yml?branch=develop&style=for-the-badge&logo=githubactions&logoColor=white" alt="Build Status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/Geo-MRP/JGMRPBot?style=for-the-badge&color=blue" alt="License"></a>
  <a href="https://www.oracle.com/java/technologies/downloads/"><img src="https://img.shields.io/badge/Java-27-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 27"></a>
</p>

---
<p align="center">
  <a href="#support">
    <img src="https://img.shields.io/badge/Support-PayPal%20%26%20Ko%2D%2DFi-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white" alt="Support GMRP">
  </a>
</p>

---

## Info

The goal of this open-source initiative is to ensure the long-term development, maintenance, and survivability of technology initially made by [ghost_of_denver](https://discord.com/users/1510279232201298022) for the [GeoFS Military Roleplay Community](https://discord.com/invite/updVrRXm4P) on Discord.

This repository aims to cover the Discord bot behavior of GMRPBot. That is, it's going to be a Discord bot with multiple different Commands and Loops, among other things, to serve the GMRP Community.

## Using JGMRPBot
### Initial Setup

Before we get started, you'll need to set up your local environment and get the code from the repository.
If you don't have [Java 27 or later](https://www.oracle.com/java/technologies/downloads/) and [Maven](https://maven.apache.org/install.html) installed, install those first.

Clone the repository:
```bash
git clone https://github.com/Geo-MRP/JGMRPBot.git
```
Navigate to the directory and install the dependencies:
```bash
cd JGMRPBot
mvn clean install
```

### Setting up the Local Environment
To start off, you'll need to create a new Discord bot and invite it to your server. You can find instructions on how to do that [here](https://docs.discord.com/developers/quick-start/getting-started#step-1-creating-an-app). Once your bot is set up, configure the environment variables to have the bot's token:
```bash
export TOKEN=<your_bot_token>
```

This repository uses SQL to store data and communicate with external services. Choose a database type:
- Use a local SQLite3 database (recommended). External services won't be available, but we'll have the DB schema and seed data available in src/main/resources/db/, which you can use to set up your local SQLite3 database.
- Use PostgreSQL for a self-hosted server database, including deployments where multiple services need to share the database.
- Oracle remains supported for deployments that use the existing Oracle database.

To use a local SQLite3 database, create a .db file, apply the schema, and seed the data:
```bash
touch data/database.db
sqlite3 data/database.db < src/main/resources/db/schema.sql
sqlite3 data/database.db < src/main/resources/db/seed.sql
```
The SQLite schema creates the force registry tables as well as `CONFIG`.
And finally configure the environment variables to point to that SQLite DB:
```bash
export DB_TYPE=SQLite
export DB_SQLITE_PATH=data/database.db
```

To use Oracle, configure the environment variables to point to the Oracle database:
```bash
export DB_TYPE=Oracle
export DB_USER=<your_db_username>
export DB_PASSWORD=<your_db_password>
export DB_CONNECT_STRING=<your_oracle_connection_string>
```

To use PostgreSQL, create a database and apply its schema and seed data (replace the connection details as needed):
```bash
psql -h localhost -U <your_db_username> -d jgmrp -f src/main/resources/db/schema-postgresql.sql
psql -h localhost -U <your_db_username> -d jgmrp -f src/main/resources/db/seed.sql
```
Then configure the PostgreSQL connection:
```bash
export DB_TYPE=PostgreSQL
export DB_URL=jdbc:postgresql://localhost:5432/jgmrp
export DB_USER=<your_db_username>
export DB_PASSWORD=<your_db_password>
```

For an existing Oracle schema with a `CONFIG` table, apply
`src/main/resources/db/schema-oracle.sql` once and then
`src/main/resources/db/seed-oracle.sql`. Replace the placeholder role IDs in
`CONFIG` with the GMRP server's Cabinet, Cartography, Developer, Nation Leader,
and Delegate role IDs before using `/forces` commands.

If the database already has the earlier force schema, apply the matching
one-time migration from `src/main/resources/db/migrations/` before starting the
updated bot. Existing forces receive a member count of `0`, invite information
of `Not provided`, and an unfrozen status. Rerun the matching seed script to add
new role config keys; its insert-only behavior preserves existing config values.

### Force Registry

The `/forces` command lists forces or shows one force's details. Cabinet,
Cartography, Developer, Nation Leader, and Delegate role IDs are read from
`CONFIG` (`CABINET_ROLE_ID`, `CARTO_ROLE_ID`, `DEV_ROLE_ID`,
`NATION_LEADER_ROLE_ID`, and `DELEGATE_ROLE_ID`). Management includes creating/deleting
forces, updating names, acronyms, colors, member counts, invite information, and
freeze duration, managing delegates and leadership, and adding/removing tags and
territories. Force leaders can manage their own force; delegates can update
their force's color, member count, and invite information. Cabinet, Cartography,
and Developer staff can use every management command. Acronyms, names, map colors, tags,
territories, and delegate Discord IDs are unique.

At startup, the bot clears its own global commands and the configured GMRP
guild's command list before registering the command definitions in the current
code. This does not remove commands owned by another Discord application (for
example, the Legacy GMRP bot); those must be removed from that application's
registration or integration separately.

Force delegate and leader roles are synchronized from the `DELEGATES` table at
startup and after delegate, leadership, creation, and deletion changes. If a
member is temporarily absent or Discord rejects a role update, the database
remains authoritative. Role changes are logged, and currently recorded members
are reconciled again at startup.

SAR parentage and change history are not represented in this schema and are not
implemented. The screenshots are schema examples; they are not inserted as seed
records.

### Running the Bot

Once the SQL DB is configured, you can simply build the jar with dependencies:
```bash
mvn clean package
```

Finally, to run the bot, run the jar with dependencies:
```bash
java -jar target/JGMRPBot-x.x.x-jar-with-dependencies.jar
```

## Contributing
Before opening an issue or pull request, please read the contribution guidelines:

**[CONTRIBUTING.md](docs/CONTRIBUTING.md)**

The guide covers:
- Coding style and formatting
- AI-assisted contributions
- Pull request expectations
- Testing guidelines

For an overview of the codebase structure, see **[ARCHITECTURE.md](docs/ARCHITECTURE.md)**.


## Security

We take the security of this project seriously. If you discover a security vulnerability, please do not report it in the public issues tracker. Instead, refer to our [Security Policy](docs/SECURITY.md) for instructions on how to properly and responsibly report vulnerabilities.

## Support
Support Geo-MRP via PayPal or Ko-Fi. Every contribution helps fund ongoing development, long-term maintenance, and server hosting costs. PayPal is the preferred way to support the project.

[![PayPal](https://img.shields.io/badge/PayPal-00457C?style=for-the-badge&logo=paypal&logoColor=white)](https://paypal.me/GMRPTech)
[![Ko-fi](https://img.shields.io/badge/Ko--fi-F16061?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/GMRP)

Supporters get special perks in the GMRP Community depending on the amount donated. [Join the server](https://discord.com/invite/updVrRXm4P) to [learn more](https://discord.com/channels/1097877635645849620/1256654929481830532/1460326591870537770).

## License

JGMRPBot - Main Discord Bot for GMRP
Copyright (C) 2026 NickFury001

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as published
by the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <https://www.gnu.org/licenses/>.
