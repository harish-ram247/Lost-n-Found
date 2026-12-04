-- The nightly cleanup job (decision 0014) looks for items expired before a cut-off.
-- Without this index each batch would scan the whole items table.
CREATE INDEX items_expires_at_idx ON items (expires_at);
