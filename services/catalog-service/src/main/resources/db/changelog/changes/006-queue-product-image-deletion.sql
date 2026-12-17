--liquibase formatted sql
--changeset catalog:006-queue-product-image-deletion splitStatements:false
CREATE TABLE product_image_deletions (
    object_key TEXT PRIMARY KEY,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_product_image_deletions_due
    ON product_image_deletions (next_attempt_at);

CREATE FUNCTION queue_product_image_deletion() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO product_image_deletions (object_key) VALUES (OLD.object_key)
    ON CONFLICT DO NOTHING;
    RETURN OLD;
END;
$$;

CREATE TRIGGER product_image_deleted
    AFTER DELETE ON product_images
    FOR EACH ROW EXECUTE FUNCTION queue_product_image_deletion();
