CREATE TABLE avatar_items (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    slot_type TEXT NOT NULL,
    CONSTRAINT avatar_items_slot_type_check
        CHECK (slot_type IN ('HAT', 'FACE_ACCESSORY', 'HANDHELD')),
    CONSTRAINT avatar_items_id_slot_type_key UNIQUE (id, slot_type)
);

CREATE TABLE avatar_equipment (
    user_id BIGINT NOT NULL REFERENCES users (id),
    slot_type TEXT NOT NULL,
    item_id TEXT NOT NULL,
    PRIMARY KEY (user_id, slot_type),
    CONSTRAINT avatar_equipment_item_slot_fkey
        FOREIGN KEY (item_id, slot_type) REFERENCES avatar_items (id, slot_type)
);
