# Spring Boot bff demo: Unleash Java SDK with bootstrap

A Spring Boot 3.5 REST app (also runs on Spring Boot 4) using the
[Unleash Java SDK](https://github.com/Unleash/unleash-java-sdk) v12.3.3, shaped like a bff service.

| Endpoint | What it does |
| --- | --- |
| `GET /api/pension-gap` | Behind flag `pensiongap`: 200 when on for the user, 404 when off |
| `GET /api/flags/{name}` | Demo/diagnostics: `enabled`, `known`, and `source` (bootstrap file or live Unleash) |

Both read the user from the `X-User-Id` header and pass it to Unleash as `userId`.

How it ties into the sync:

```
Flag changed in Unleash ──► sync PR updates unleash/flags/ and unleash/bootstrap/ ──► merge
                                                                                 │
Maven build packs unleash/bootstrap/<env>.json into the jar ◄─────────────────────┘
                                                                                 │
App starts: answers from the bootstrap at once (even if Unleash is down),
then switches to live state once it reaches Unleash.
```

## Code
- `unleash/UnleashConfiguration.java`: the single `Unleash` bean (bootstrap provider, backup file,
  offline mode, shutdown on context close)
- `unleash/UnleashProperties.java`: `unleash.*` settings from `application.yml`
- `web/PensionGapController.java`: the flagged endpoint
- `web/FlagController.java`: flag state and source, for the demo
- `src/test/.../BootstrapTest.java`: starts the app with no Unleash connection and checks it answers
  from the bootstrap with the state git records (runs in CI: `.github/workflows/java-demo.yml`)

The configuration is written by hand rather than with `springboot-unleash-starter`: the starter's
v2.0.0 targets Spring Boot 4.1 and has no bootstrap setting, while this bean works on Boot 3 and 4.

## Run

Needs JDK 17+ and Maven.

```
mvn -f java-demo/pom.xml package
```

**Offline** (bootstrap only):
```
java -jar java-demo/target/bff-unleash-demo.jar
curl http://localhost:8080/api/flags/pensiongap
curl -i -H "X-User-Id: alice" http://localhost:8080/api/pension-gap
```

**Live** (bootstrap first, then Unleash), macOS / Linux:
```
export UNLEASH_URL="https://<unleash-host>"
export UNLEASH_CLIENT_TOKEN="<backend token for development>"
java -jar java-demo/target/bff-unleash-demo.jar
```
Windows PowerShell: `$env:UNLEASH_URL = "..."` and `$env:UNLEASH_CLIENT_TOKEN = "..."` instead of `export`.

On macOS, JDK 17 and Maven: `brew install openjdk@17 maven` (or your company's standard JDK).
Toggle `pensiongap` in Unleash: within about 5 seconds `/api/pension-gap` switches between 200 and 404,
`/api/flags/pensiongap` shows `"source": "Unleash server (live)"`, and a sync PR records the change.

The backend token comes from Unleash: Admin settings → API access → New API token →
type **Backend** (Client in older versions), environment **development**.

| Variable | Default | Meaning |
| --- | --- | --- |
| `UNLEASH_URL` | empty = offline | Instance base URL; `/api` is added |
| `UNLEASH_CLIENT_TOKEN` | empty = offline | Backend token for the environment |
| `UNLEASH_ENVIRONMENT` | `development` | Picks `classpath:bootstrap/<env>.json` |
| `UNLEASH_BOOTSTRAP_FILE` | from the environment | Another location (`classpath:` or a file path) |
| `UNLEASH_BACKUP_FILE` | fresh temp file per start | Set a fixed path in a real service |
| `PORT` | `8080` | HTTP port |

## Taking it to the company bff
- Copy `UnleashConfiguration`, `UnleashProperties` and the `unleash:` block of `application.yml`.
- Add the `../unleash/bootstrap` resource block from `pom.xml` (or copy the bootstrap file into the bff repo
  in the sync workflow) so the jar ships the latest flag state.
- Set `UNLEASH_BACKUP_FILE` to a fixed writable path; the SDK prefers its backup over the bootstrap,
  and the bootstrap covers cold starts on new containers.
- One `Unleash` bean per app; build the `UnleashContext` from the authenticated user, not a header.
