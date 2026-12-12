ALTER TABLE payments
 MODIFY COLUMN client_user_id BIGINT NULL,
 ADD COLUMN guest_client_info_id BIGINT NULL,
 ADD CONSTRAINT fk_payment_guest_client FOREIGN KEY(guest_client_info_id) REFERENCES client_info(id) ON DELETE RESTRICT,
 ADD CONSTRAINT ck_payment_payer CHECK((client_user_id IS NOT NULL AND guest_client_info_id IS NULL) OR (client_user_id IS NULL AND guest_client_info_id IS NOT NULL));
ALTER TABLE payment_idempotency_keys
 MODIFY COLUMN client_user_id BIGINT NULL,
 ADD COLUMN guest_client_info_id BIGINT NULL,
 ADD CONSTRAINT fk_payment_key_guest FOREIGN KEY(guest_client_info_id) REFERENCES client_info(id) ON DELETE RESTRICT,
 ADD CONSTRAINT uk_payment_guest_key UNIQUE(guest_client_info_id,key_hash),
 ADD CONSTRAINT ck_payment_key_payer CHECK((client_user_id IS NOT NULL AND guest_client_info_id IS NULL) OR (client_user_id IS NULL AND guest_client_info_id IS NOT NULL));
