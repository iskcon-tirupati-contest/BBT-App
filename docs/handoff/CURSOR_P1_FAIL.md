# P1 test failure — for Claude (do not deploy)

**Cursor ran:** `cd backend && npm test` on 2026-12-05.
**Result:** 19 pass / **2 fail**. No commit, no deploy.

## Failures

### `stall returns to godown; only godown keeper receives it`
```
Expected values to be strictly equal: 43 !== 40
at inventory.test.mjs:63  assert.equal(await qtyAt(S.g, S.x), 40);
```

### `short challan: close needs notes; admin can restore shortfall to source`
```
Expected values to be strictly equal: 38 !== 35
at inventory.test.mjs:74  assert.equal(await qtyAt(S.g, S.x), 35);
```

## Diagnosis (Cursor — do not patch)

Looks like **wrong expected quantities in the test**, not an API bug.

Stock of X at godown after prior steps:
1. Receipt 50 → G=50
2. Dispatch 10, stall receive-all → G=40, A=10
3. Stall returns 3, godown receive-all → **G should be 43** (40+3), A=7  
   Test asserts G===40 → fails with actual **43**.
4. Short challan then dispatches 5 from that baseline → G=38 after ship; close without restore leaves G=**38**.  
   Test asserts G===35 (assumes baseline was still 40) → fails with actual **38**.

Stall assertions in those tests (A=7, A=10) appear consistent with the same flow.

## Suggested fix for Claude
In `backend/test/inventory.test.mjs`:
- line 63: expect `43` instead of `40`
- line 74: expect `38` instead of `35`
- line 79: after restore of c3 (4 units back), expect godown `38` still? Wait — restore puts shortfall back: c3 dispatched 4 from G=38→34 in transit; restore all 4 → G=38 again. Current assert `assert.equal(await qtyAt(S.g, S.x), 35)` on line 79 would also be wrong once line 74 is fixed — should be **38**.

After fixing expectations, re-run `npm test` (expect 12+9=21 pass), then Cursor will commit/push/deploy per `CURSOR_P1.md`.
