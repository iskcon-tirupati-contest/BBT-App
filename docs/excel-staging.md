# Excel staging (review only)

Install Python dependencies in a virtual environment: openpyxl and xlrd. Run tools/extract_import.py FILE SHEET KIND OUTPUT.json. This preserves nonempty rows, original row numbers and cell values, including headings and totals. Cached formula values may be absent or stale; verify source totals independently. No automatic SKU matching is attempted.

Add a fresh UUID requestId to the JSON and submit to POST /imports/stage with an administrator bearer token. GET /imports lists batches; POST /imports/preview accepts batchId and offset (200 rows per page); POST /imports/reject accepts batchId and requestId. All routes require super_admin. No apply endpoint exists yet. Do not stage real files on public infrastructure until security review. Never commit actual workbooks or extracted data. The API JSON body size limit may require adjustment for large sheets; do not split a batch without defining a chunk protocol.

Next: workbook-specific normalization, explicit SKU mappings, price and stock reconciliation, approval and atomic ledger-backed application.
