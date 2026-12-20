# notification

Emails to shoppers. It is called by other services and never calls them.

| Folder in `src/main/` | What it holds |
|---|---|
| `java/.../api/` | The emails that other services can ask for |
| `java/.../internal/` | The table of emails that wait, and the jobs that send them, warn about them and clean up |
| `java/.../internal/transport/` | Amazon's mail service, and SMTP for the fake inbox |
| `resources/email/` | The texts, two files for each email |

What this service owns, promises and refuses is described in [docs/services/notification/](../../docs/services/notification/README.md).
