# Setting up a database server

Parent: [docs/](../../docs/README.md)

`create-roles.sql` creates the shop's database and its two roles.
A role is a database user with its own password and rights.

| Role | Used by | May |
|---|---|---|
| `pk_migrator` | The migrate command, for a few seconds per release | Create and change tables |
| `pk_app` | The running shop | Read and change rows, where a migration allowed it |

## On your own machine

There is nothing to do. The database in [infra/compose](../../infra/compose/README.md) runs the script by itself the first time it starts.

## On a server

Once per database server, as its administrator, with `psql` version 15 or newer.
The script reads the two passwords from the environment, so they never appear in the command:

```
psql "host=<database address> user=<administrator> dbname=postgres sslmode=require" -f ops/database/create-roles.sql
```

The administrator does not have to be all-powerful.
It needs the right to create roles and databases, which the one on AWS has.

Running the script again is safe.
It leaves the data alone and sets both passwords again, which is also how to change them.
