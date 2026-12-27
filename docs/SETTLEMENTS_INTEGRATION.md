# Settlements integration contracts

Two server-only SPIs: officer origin (`api.officer`, API 2, schema 1) and training (`api.training`, API 2, schema 1).

# Officer origin integration contract (API 2, schema 1)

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

For officers that hold a receipt from you, RTS writes a summary when a drill session ends or a battle ends (flushed at most once per minute). API 2 adds `kind`: `"drill"` or `"battle"`. Officers carrying an administrator override are never summarised, so debug edits cannot become dynastic knowledge. Fields:
- `kind`;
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

# Training integration contract (API 2, schema 1)

Ordinary training and deliberate rest are **initiated exclusively by the provider** (intended: Last Pagans Settlements). The provider decides who may drill or rest, where and with how many men, and reserves its own capacity. RTS executes the mechanics (accrual, costs, rest recovery, revalidation) and never authorizes training on its own. Without a provider there is no ordinary training: no standalone grounds, no field drill and no player-facing fallback. A provider can never touch training values, morale or orders directly.

## Registering

```java
// during common setup, before the server starts (the registration window closes at server start)
TrainingAuthority authority = TrainingGroundIntegration.register("settlements", new YourProvider());
if (authority == null) { /* refused: wrong id, mod not loaded, schema mismatch, late or second registration */ }
```

**Policy:**
- Only one trusted mod id may register. It is `settlements` by default, overridable with `-Drecruits_rts.trainingGroundProvider=<id>`.
- That mod must be loaded, and `schemaVersion()` must equal `TrainingGroundIntegration.SCHEMA_VERSION`.
- The first registration wins; any later call, including one with the same id, returns null.
- Registration closes on `ServerAboutToStartEvent`.
- Keep the returned `TrainingAuthority` private. It is the only object that can start sessions.

## Provider → RTS (`TrainingAuthority`, server thread)

```java
TrainingStartResult begin(UUID groupId, TrainingActivity activity, TrainingGroundLease lease);
boolean end(UUID groupId);
boolean active(UUID groupId);
```

**`begin` checks the mechanics' own preconditions:**
- drill is enabled;
- the regiment is loaded, not routed and not threatened;
- for DRILL, the assigned officer is within command range, with at least two men.

**It then validates the lease against the regiment's real state.** RTS rejects any lease that:
- is for another dimension;
- does not contain the regiment;
- has a region larger than 256 × 96 × 256;
- has capacity above 2048, or reserves fewer men than are present;
- expires in the past or more than 12000 ticks ahead;
- lacks the activity;
- has an efficiency outside 0.5–1.5;
- or carries an unsafe id.

**Result codes:**
- `started` on success;
- otherwise `disabled`, `not_loaded`, `routed`, `threat`, `no_officer`, `officer_away`, `too_few`, `invalid_lease` (with the first problem in `detail`), `wrong_thread` or `not_authorized`.

On a refusal RTS does not call `release`: the reservation is still yours to free. A running session of the same regiment is ended (and released) before a new one starts.

## RTS → provider (`TrainingGroundProvider`, server thread)

```java
int schemaVersion();
TrainingGroundDecision renew(TrainingGroundLease lease, TrainingGroundRequest current); // within 600 ticks of expiry
void release(String token);  // exactly once per started session, whatever ended it; must be idempotent
```

- A denied renewal or a thrown exception ends the session (fail closed).
- A session also ends on any battle order, rout, threat, officer loss, leaving the leased region, dimension change, or your own `end`.
- Sessions are runtime only. After a restart your leases simply expire; start them again if they still apply.

## Testing

`dev-tests/DecisiveBattleSelfTest.java` contains a mock provider. It covers:
- the trusted id, registration window and single provider;
- that only the returned authority starts sessions, and that a stale authority cannot;
- lease validation;
- single release;
- fail-closed exceptions.

**Status:** no live Settlements training provider exists yet, so ordinary training is unavailable until one is installed. Administrators can still test with `/rts training start drill|rest`.

## Not provided by RTS

- Any dynasty, family, inheritance or settlement simulation.
- Client-side access: the SPI is server only, and nothing about an officer's origin is sent to players other than the owner.
- A Settlements-side implementation. The provider in the Settlements mod does not exist yet; this repository ships only the contract, the mock provider and these docs.
