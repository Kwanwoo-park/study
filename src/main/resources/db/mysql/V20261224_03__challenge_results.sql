SET @closed_sql = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='daily_challenge' AND column_name='closed_on'), 'DO 0',
    'ALTER TABLE daily_challenge ADD COLUMN closed_on DATE');
PREPARE close_change FROM @closed_sql;
EXECUTE close_change;
DEALLOCATE PREPARE close_change;

-- Earlier releases had only a flag. Cap the last possible day at migration day in Korea.
UPDATE daily_challenge SET closed_on=LEAST(ends,DATE(UTC_TIMESTAMP()+INTERVAL 9 HOUR))
WHERE closed=1 AND closed_on IS NULL;
