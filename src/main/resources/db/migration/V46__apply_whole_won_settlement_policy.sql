-- Reallocate only untouched balances held solely by fractional won.
-- Existing refunds, approvals, reviews and payout history require their original review.
CREATE TEMPORARY TABLE whole_won_candidates (payment_id BIGINT PRIMARY KEY, fee_delta DECIMAL(15,2) NOT NULL);
START TRANSACTION;
INSERT INTO whole_won_candidates(payment_id,fee_delta)
SELECT b.payment_id, FLOOR(b.gross*b.platform_rate)-(b.gross*b.platform_rate)
FROM settlement_balances b JOIN payments p ON p.id=b.payment_id
WHERE p.status='PAID' AND b.policy_version<>'BASE_ALLOCATION_10_90_WHOLE_WON_V2'
  AND b.simulation_rounding=b'0' AND b.held=b'1'
  AND b.gross=FLOOR(b.gross) AND b.gross*b.platform_rate<>FLOOR(b.gross*b.platform_rate)
  AND b.refunded=0 AND b.reserved=0 AND b.paid=0 AND b.recoverable=0 AND b.review_sequence=0
  AND NOT EXISTS (SELECT 1 FROM payment_refund_requests x WHERE x.payment_id=b.payment_id)
  AND NOT EXISTS (SELECT 1 FROM financial_approvals x WHERE x.payment_id=b.payment_id)
  AND NOT EXISTS (SELECT 1 FROM financial_operations x WHERE x.payment_id=b.payment_id)
  AND NOT EXISTS (SELECT 1 FROM settlement_reviews x WHERE x.payment_id=b.payment_id)
  AND NOT EXISTS (SELECT 1 FROM internal_payouts x WHERE x.payment_id=b.payment_id);
INSERT INTO financial_ledger_entries(payment_id,operation_id,movement_key,bucket,signed_amount,created_at,updated_at)
SELECT payment_id,NULL,CONCAT('whole-won-v2:',payment_id),'PLATFORM_FEE',fee_delta,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6)
FROM whole_won_candidates;
INSERT INTO financial_ledger_entries(payment_id,operation_id,movement_key,bucket,signed_amount,created_at,updated_at)
SELECT payment_id,NULL,CONCAT('whole-won-v2:',payment_id),'EXPERT_PAYABLE',-fee_delta,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6)
FROM whole_won_candidates;
UPDATE settlement_balances b JOIN whole_won_candidates c ON c.payment_id=b.payment_id
SET b.policy_version='BASE_ALLOCATION_10_90_WHOLE_WON_V2',b.held=b'0',b.version=b.version+1,b.updated_at=CURRENT_TIMESTAMP(6);
COMMIT;
DROP TEMPORARY TABLE whole_won_candidates;
