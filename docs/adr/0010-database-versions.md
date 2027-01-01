# ADR 0010: Every change to the database is a numbered file

Status: Accepted

## Context

Until slice 12 Hibernate changed the tables at every start (`ddl-auto=update`). It only adds. Lists of allowed values, types and old
columns needed a script by hand after most slices, and nothing recorded which scripts a database had. A comparison of the developer's
database with a new one, both with the same code, found five missing lists of allowed values, one that was too short, and two
columns that no code used.

## Decision

1. Flyway applies the files in `db/migration` in order when the application starts. File 1 has every table as it was on that day.
2. Hibernate only checks the tables (`ddl-auto=validate`), and the application does not start when they do not fit.
3. That check does not see a missing list of allowed values, unique key, index or NOT NULL. So a test compares everything
   PostgreSQL knows about the tables from the files with what Hibernate would make for the code.
4. A merged file is never changed. A mistake is corrected in the next file, and there is no way back except the backup.
5. Accounts, posting rules and taxes are not in the files. They belong to a company, not to the program.
6. A database from before Flyway is taken over once, by hand, with `docs/demo/slice13-upgrade.sql`. The application refuses a filled
   database that is not marked, so that it never takes over the wrong one.

## Consequences

- Every database with the same code has the same tables, and the table `flyway_schema_history` says since when.
- A new field needs an entity change and a file. The test names what is missing.
- The database tests use the same files, so each test run also tries them on an empty database.
- The files run when the application starts, so a long change would keep it closed. For a big table that needs a plan of its own.
