-- Safe upgrade for an existing utangpal database. Does not delete existing records.
USE utangpal;

CREATE TABLE IF NOT EXISTS fund_expenses (
  id INT AUTO_INCREMENT PRIMARY KEY,
  fund_id INT NULL,
  event_name VARCHAR(150) NOT NULL,
  description VARCHAR(255),
  amount DECIMAL(12,2) NOT NULL,
  expense_date DATE NOT NULL,
  recorded_by VARCHAR(50),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_fund_expenses_fund_date (fund_id, expense_date),
  CONSTRAINT fk_fund_expenses_legacy_source FOREIGN KEY (fund_id) REFERENCES fund_sources(id)
);

SET @fund_expense_fk = (
  SELECT CONSTRAINT_NAME
  FROM information_schema.KEY_COLUMN_USAGE
  WHERE CONSTRAINT_SCHEMA = DATABASE()
    AND TABLE_NAME = 'fund_expenses'
    AND COLUMN_NAME = 'fund_id'
    AND REFERENCED_TABLE_NAME = 'fund_sources'
  LIMIT 1
);
SET @drop_fund_expense_fk = IF(
  @fund_expense_fk IS NULL,
  'SELECT 1',
  CONCAT('ALTER TABLE fund_expenses DROP FOREIGN KEY `', REPLACE(@fund_expense_fk, '`', '``'), '`')
);
PREPARE drop_fund_expense_fk_stmt FROM @drop_fund_expense_fk;
EXECUTE drop_fund_expense_fk_stmt;
DEALLOCATE PREPARE drop_fund_expense_fk_stmt;

ALTER TABLE fund_expenses MODIFY fund_id INT NULL;
ALTER TABLE fund_expenses
  ADD CONSTRAINT fk_fund_expenses_legacy_source FOREIGN KEY (fund_id) REFERENCES fund_sources(id);

CREATE TABLE IF NOT EXISTS fund_expense_allocations (
  expense_id INT NOT NULL,
  fund_id INT NOT NULL,
  amount DECIMAL(12,2) NOT NULL,
  PRIMARY KEY (expense_id, fund_id),
  INDEX idx_fund_expense_allocations_fund (fund_id),
  FOREIGN KEY (expense_id) REFERENCES fund_expenses(id) ON DELETE CASCADE,
  FOREIGN KEY (fund_id) REFERENCES fund_sources(id)
);

INSERT IGNORE INTO fund_expense_allocations (expense_id, fund_id, amount)
SELECT id, fund_id, amount
FROM fund_expenses
WHERE fund_id IS NOT NULL;
