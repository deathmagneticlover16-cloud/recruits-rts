# Officer origin integration contract (API 1, schema 1)

RTS exposes a small server-only SPI in `ee.lastpagans.recruitsrtscamera.api.officer`. A
campaign mod (intended: Last Pagans Settlements) can tell RTS where an officer came from, and
RTS can report back what that officer did in service.

RTS does **not** simulate dynasties, families, inheritance or settlement politics, and a
provider can **never** set raw capabilities, training, morale, orders or regiment state.

RTS works fully without a provider: officers then start at ordinary expertise (20) with
learning potential 1.0.

## Registering

```java
// in your mod's common setup (server side), only if recruits_rts_camera is loaded
OfficerIntegration.register("yourmodid", new YourProvider());
```

**Registration policy:**
- The mod id must belong to a mod that is actually loaded. RTS checks it with `ModList`, installed in the RTS mod constructor.
- The first verified mod wins. The same mod may register again (for example after a reload); a different mod is refused, and `register` returns false.
- `unregister("yourmodid")` removes it.
- Operators can inspect it with `/rtsofficer status`: provider id, call count and number of rejected profiles.

## Queries (RTS → provider)

```java
OfficerOriginResult query(String dimensionId, UUID recruitUuid);
```

Return exactly one of:
- `new OfficerOriginResult.Valid(profile)`
- `new OfficerOriginResult.NoAssociation()`: this commander is not one of yours.
- `new OfficerOriginResult.Unavailable(reason)`: temporary, for example data not loaded yet.
- `new OfficerOriginResult.Incompatible(reason)`: you cannot answer this schema.

**When and how RTS asks:**
- RTS asks only for a Commander Recruit that is the assigned, valid officer of a regiment, every 5 seconds at most.
- Answers are cached: at most 512 entries (LRU), 5 minutes each.
- At most 8 provider calls are made per tick. Over budget, the cached answer is used, or `Unavailable`.
- Any `Throwable` thrown by the provider is contained and treated as `Unavailable`. It never reaches the server tick.
- An answer with a lower `revision` than one already seen for that recruit is ignored as stale.
- `OfficerIntegration.invalidate(uuid)` forces a fresh query, and `clearCache()` clears everything.
- The cache is cleared on server stop, and a commander's entry is invalidated when that commander dies.

### `OfficerOriginProfile` (immutable, validated)

| Field | Rule |
| --- | --- |
| `schemaVersion` | must be `OfficerIntegration.SCHEMA_VERSION` (1) |
| `externalOfficerId` | 1-64 chars of `[A-Za-z0-9:_./-]`; your stable id for this individual |
| `recruitUuid` | must equal the queried UUID (identity forgery is rejected) |
| `dynastyId` | optional, same character rule |
| `displayName` | optional, at most 48 printable characters; shown to the owner only |
| `revision` | ≥ 0, increase it when the profile changes |
| `startingKnowledge` | per `MilitaryDomain` (FOOT, MOUNTED, MISSILE, LEADERSHIP), 0..60 |
| `learningPotential` | per domain, 0.5..2.0 |

Any rule violation rejects the whole profile and increments `rejectedProfiles`. A rejected profile counts as no valid answer.

### How RTS uses a valid profile

- **Starting knowledge** is applied **once per individual**:
  - Each domain is raised to at least that value. Earned expertise is never lowered.
  - RTS records your `externalOfficerId` as a receipt on the commander. Later profiles never re-apply starting knowledge, even with a new revision.
- **Learning potential** multiplies officer expertise growth in that domain. It applies only while a current `Valid` answer exists; otherwise the multiplier is 1.0.
- RTS translates both through its own bounded formulas (see `REGIMENT_SYSTEM.md` §4). Soldier training still requires the officer to be present and actually serving.

## Service summaries (RTS → provider)

```java
default boolean acceptServiceSummary(OfficerServiceSummary summary) { return false; }
```

For officers that hold a receipt from you, RTS writes a summary after roughly every 30 minutes of eligible service:
- `summaryId`: a deterministic UUID per officer and sequence;
- `externalOfficerId` and `recruitUuid`;
- `sequence`: increasing per officer;
- `serviceMinutes`;
- `expertise`: current values;
- `expertiseGained`: gained in this period.

**Delivery:**
- Summaries wait in a persisted, bounded outbox of 64 entries.
- RTS offers at most 4 per minute.
- Return `true` to acknowledge. RTS then removes that summary.
- Return `false` (or throw) to refuse. RTS stops for that round and retries later.
- Acknowledge **idempotently by `summaryId`**: a crash between your acknowledgement and RTS saving can cause one re-delivery.
- While the outbox is full, nothing is lost. Service keeps accumulating on the officer and is summarised once space frees.

## Testing your provider

`dev-tests/OfficerIntegrationSelfTest.java` contains a mock provider. It exercises:
- absence of a provider;
- registration policy;
- one-time starting knowledge;
- the potential fallback;
- caching and stale revisions;
- every validation rejection, including identity forgery;
- failure containment;
- the call budget;
- summary acknowledgement and idempotency;
- the once-per-session battle award.

No Minecraft runtime is needed:

```bash
javac -encoding UTF-8 -d /tmp/rts-api src/main/java/ee/lastpagans/recruitsrtscamera/regiment/*.java src/main/java/ee/lastpagans/recruitsrtscamera/api/officer/*.java dev-tests/OfficerIntegrationSelfTest.java && java -cp /tmp/rts-api OfficerIntegrationSelfTest
```

## Not provided by RTS

- Any dynasty, family, inheritance or settlement simulation.
- Client-side access: the SPI is server only, and nothing about an officer's origin is sent to players other than the owner.
- A Settlements-side implementation. The provider in the Settlements mod does not exist yet; this repository ships only the contract, the mock provider and these docs.
