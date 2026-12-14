# Java SDK demo with bootstrap

A small console app using the [Unleash Java SDK](https://github.com/Unleash/unleash-java-sdk) v12.3.3.
Every 2 seconds it prints whether `pensiongap` is on and where the answer came from.

How it connects to the sync:

```
Flag changed in Unleash ──► sync PR updates flags/ and bootstrap/<env>.json ──► merge
                                                                                 │
java-demo build packs bootstrap/<env>.json into the jar ◄────────────────────────┘
                                                                                 │
App starts: answers from the bootstrap at once (even if Unleash is down),
then switches to live state when it reaches Unleash.
```

## Run

Needs JDK 17+ and Maven.

```
mvn -f java-demo/pom.xml package
```

**Offline** (bootstrap only, no Unleash connection):
```
java -jar java-demo/target/unleash-java-demo-1.0.0.jar
```

**Live** (bootstrap first, then Unleash):
```
# PowerShell
$env:UNLEASH_URL = "https://eu.app.getunleash.io/<instance>"
$env:UNLEASH_CLIENT_TOKEN = "<backend token for development>"
java -jar java-demo/target/unleash-java-demo-1.0.0.jar
```
Then toggle `pensiongap` in Unleash: the app prints `<-- changed` within about 5 seconds,
and a sync PR records the change in `flags/` and `bootstrap/`.

The backend token comes from Unleash: Admin settings → API access → New API token →
type **Backend** (called Client in older versions), environment **development**.

| Variable | Default | Meaning |
| --- | --- | --- |
| `UNLEASH_URL` | empty = offline | Instance base URL, `/api` is added |
| `UNLEASH_CLIENT_TOKEN` | empty = offline | Backend token for the environment |
| `UNLEASH_ENVIRONMENT` | `development` | Picks `classpath:bootstrap/<env>.json` |
| `UNLEASH_BOOTSTRAP_FILE` | from the environment | Another bootstrap location (`classpath:` or a file path) |
| `FLAG` | `pensiongap` | Flag to watch |
| `RUN_SECONDS` | `0` = until Ctrl+C | Stop after N seconds |
| `EXPECT` | empty | `true`/`false`: exit 1 if the first answer differs (CI check) |

## Notes for a real service
- The SDK prefers its own backup file (`unleash-repo.json` in the temp folder) over the bootstrap.
  The demo uses a fresh backup path each run so the bootstrap is always visible; a real service can
  keep the default, and the bootstrap covers a cold start on a new container.
- Keep one `Unleash` instance per app (a singleton / Spring bean).
- In Spring Boot, the same bootstrap file can be set with `UNLEASH_BOOTSTRAP_FILE=classpath:bootstrap/production.json`.
