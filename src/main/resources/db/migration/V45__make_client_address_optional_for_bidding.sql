-- Promote only open requests that meet the new company-info completeness rule.
-- Closed, cancelled, selected and paid requests retain their recorded stages.
UPDATE announcement a
JOIN client_info c ON c.id=a.client_info_id
SET a.progress_step='STEP_2_BID_CLOSED',a.updated_at=CURRENT_TIMESTAMP(6)
WHERE a.status='ACTIVE' AND a.progress_step='STEP_1_REGISTERED'
  AND c.company_name IS NOT NULL AND TRIM(c.company_name)<>''
  AND c.business_number IS NOT NULL AND TRIM(c.business_number)<>'';
