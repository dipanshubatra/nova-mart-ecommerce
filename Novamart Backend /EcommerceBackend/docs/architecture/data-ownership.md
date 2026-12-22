# Data Ownership and Migration Strategy

## Ownership map

| Service | Authoritative data | Data it must not own |
|---|---|---|
| Identity | Accounts, credential hashes, identity lifecycle | Orders, product stock |
| Catalog | Product descriptions, categories, published prices | Available stock, payment status |
| Inventory | Stock adjustments, availability, reservations | Product marketing content, order lifecycle |
| Cart | Editable basket contents and customer association | Final order, authoritative price/stock |
| Order | Order lines/snapshots, order status, checkout saga | Provider credentials or stock ledger |
| Payment | Payment attempts, provider references, webhook inbox, refund state | Customer password, inventory quantity |
| Fulfilment (conditional) | Shipment, package, delivery state | Payment source of truth |
| Analytics | Rebuildable projections/aggregates | Transactional source of truth |

Cross-service references use stable IDs, not cross-database foreign keys. Services do not issue SQL against each other's tables. A service can maintain a projection populated by events when a query needs data from multiple owners; document its freshness and rebuild procedure.

## Database recommendation

Use one relational database technology initially unless workload evidence supports another. Each service owns its schema, migration history, credentials, backups, and connection-pool budget. Physical separation can follow when failure isolation, compliance, scaling, or restore boundaries justify the cost. Avoid introducing several database types for learning value alone.

## Order snapshots

At checkout, persist the product identifier plus the terms needed to preserve the purchase record: display name/SKU, unit price, currency, discounts, tax/shipping treatment, quantity, and other legally/business-relevant fields. Later Catalog changes must not rewrite historical order facts. Define rounding, currency, tax, and promotion policies before implementation.

## Schema and release evolution

- Use versioned database migration tooling; migrations are reviewed and run through deployment sequencing.
- Prefer expand-and-contract: add compatible fields/tables, deploy readers/writers compatible with both forms, backfill, switch behavior, then remove obsolete schema in a later release.
- Avoid destructive migration and dependent code rollout in one irreversible step.
- Make backfills bounded, restartable, observable, and safe to rerun.
- Index based on real query patterns; verify plans and avoid unbounded result sets.
- Keep local seed data synthetic and explicit; never copy production secrets/data casually.

## Monolith data extraction sequence

1. Inventory all reads/writes to the candidate data and identify hidden jobs/reporting consumers.
2. Decide the future authoritative owner and contract.
3. Add compatibility mechanisms and migration observability before cutover.
4. Backfill existing records into the new owner using repeatable checkpoints.
5. Compare counts, key fields, and business invariants; resolve discrepancies.
6. Route writes to one authoritative owner. Avoid permanent dual writes; if temporary dual writes are unavoidable, define reconciliation and a removal date.
7. Switch reads/callers progressively, monitor errors and consistency, preserve rollback path.
8. Remove old access only after evidence shows no consumer remains.

## Transaction, pool, backup, and recovery rules

Transactions remain local to one service database. Cross-service work uses explicit saga state and compensation. Set connection-pool limits based on database capacity multiplied across all deployed replicas. Monitor pool wait, query latency, lock contention, and saturation. Define backup retention, restore objectives, point-in-time recovery if available, and regularly rehearse restore. A backup that has never been restored is not verified recovery evidence.
