ALTER TABLE product_search_aliases
    ADD COLUMN attributes JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE INDEX idx_product_search_aliases_attributes
    ON product_search_aliases
    USING GIN (attributes jsonb_path_ops);