-- Order-to-Audit schema (MySQL 8). Money: DECIMAL(14,2); rates: DECIMAL(14,4); quantities: DECIMAL(14,3).

CREATE TABLE app_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  full_name VARCHAR(100) NOT NULL,
  role VARCHAR(20) NOT NULL,              -- ADMIN, SALESMAN, PRODUCTION, ACCOUNTANT, OWNER
  active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE setting (
  setting_key VARCHAR(50) PRIMARY KEY,
  setting_value VARCHAR(255) NOT NULL
);

CREATE TABLE doc_counter (               -- gap-free numbering per document type and financial year
  doc_type VARCHAR(10) NOT NULL,
  fy VARCHAR(7) NOT NULL,
  last_no INT NOT NULL DEFAULT 0,
  PRIMARY KEY (doc_type, fy)
);

-- One table for raw materials, packaging and finished goods so the stock ledger has a single clean FK.
CREATE TABLE item (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(30) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL,
  item_type VARCHAR(12) NOT NULL,         -- RAW, PACKAGING, FINISHED
  base_unit VARCHAR(10) NOT NULL,         -- unit in which stock is kept
  packs_per_carton INT NULL,
  hsn_code VARCHAR(10) NULL,
  gst_rate DECIMAL(5,2) NOT NULL DEFAULT 0,
  selling_price DECIMAL(14,2) NULL,
  avg_rate DECIMAL(14,4) NOT NULL DEFAULT 0,   -- moving weighted-average cost per base unit
  reorder_level DECIMAL(14,3) NOT NULL DEFAULT 0,
  active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE supplier (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(120) NOT NULL,
  gstin VARCHAR(15) NULL,
  phone VARCHAR(20) NULL,
  address VARCHAR(255) NULL
);

CREATE TABLE customer (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(120) NOT NULL,
  customer_type VARCHAR(12) NOT NULL,     -- RETAILER, DISTRIBUTOR
  gstin VARCHAR(15) NULL,
  state_code VARCHAR(2) NOT NULL,         -- place of supply
  address VARCHAR(255) NULL,
  phone VARCHAR(20) NULL,
  salesman_id BIGINT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  FOREIGN KEY (salesman_id) REFERENCES app_user(id)
);

CREATE TABLE customer_price (
  customer_id BIGINT NOT NULL,
  item_id BIGINT NOT NULL,
  price DECIMAL(14,2) NOT NULL,
  PRIMARY KEY (customer_id, item_id),
  FOREIGN KEY (customer_id) REFERENCES customer(id),
  FOREIGN KEY (item_id) REFERENCES item(id)
);

CREATE TABLE bom (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  product_id BIGINT NOT NULL UNIQUE,      -- one BOM per finished product
  yield_packets DECIMAL(14,3) NOT NULL,   -- expected packets per batch
  FOREIGN KEY (product_id) REFERENCES item(id)
);

CREATE TABLE bom_line (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  bom_id BIGINT NOT NULL,
  item_id BIGINT NOT NULL,
  qty DECIMAL(14,3) NOT NULL,             -- per batch, in `unit`
  unit VARCHAR(10) NOT NULL,
  per_pack BOOLEAN NOT NULL DEFAULT FALSE, -- TRUE: one consumed per packet made (e.g. pouch), including damaged ones
  FOREIGN KEY (bom_id) REFERENCES bom(id),
  FOREIGN KEY (item_id) REFERENCES item(id)
);

CREATE TABLE purchase (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  purchase_no VARCHAR(20) NULL,
  supplier_id BIGINT NOT NULL,
  supplier_invoice_no VARCHAR(40) NULL,
  purchase_date DATE NOT NULL,
  taxable_total DECIMAL(14,2) NOT NULL,
  gst_total DECIMAL(14,2) NOT NULL,
  total DECIMAL(14,2) NOT NULL,
  created_by VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (supplier_id) REFERENCES supplier(id)
);

CREATE TABLE purchase_line (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  purchase_id BIGINT NOT NULL,
  item_id BIGINT NOT NULL,
  qty DECIMAL(14,3) NOT NULL,             -- as entered
  unit VARCHAR(10) NOT NULL,
  qty_base DECIMAL(14,3) NOT NULL,        -- converted to the item's base unit
  rate DECIMAL(14,4) NOT NULL,            -- per entered unit
  taxable DECIMAL(14,2) NOT NULL,
  gst_rate DECIMAL(5,2) NOT NULL DEFAULT 0,
  gst_amount DECIMAL(14,2) NOT NULL DEFAULT 0,
  FOREIGN KEY (purchase_id) REFERENCES purchase(id),
  FOREIGN KEY (item_id) REFERENCES item(id)
);

-- The single source of truth for stock. Balance = SUM(qty_in - qty_out). Rows are never updated or deleted.
CREATE TABLE stock_ledger (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  item_id BIGINT NOT NULL,
  txn_date DATE NOT NULL,
  movement_type VARCHAR(20) NOT NULL,     -- OPENING, PURCHASE, PRODUCTION_ISSUE, PACKAGING_ISSUE, PRODUCTION_OUTPUT, DISPATCH, DISPATCH_REVERSAL, ADJUSTMENT
  qty_in DECIMAL(14,3) NOT NULL DEFAULT 0,
  qty_out DECIMAL(14,3) NOT NULL DEFAULT 0,
  rate DECIMAL(14,4) NOT NULL DEFAULT 0,
  value_amount DECIMAL(14,2) NOT NULL DEFAULT 0,
  balance_after DECIMAL(14,3) NOT NULL,
  source_type VARCHAR(20) NOT NULL,       -- PURCHASE, PRODUCTION_RUN, INVOICE, ADJUSTMENT, OPENING
  source_id BIGINT NULL,
  source_ref VARCHAR(40) NULL,            -- human-readable document number
  remarks VARCHAR(255) NULL,
  created_by VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (item_id) REFERENCES item(id),
  INDEX idx_ledger_item (item_id, id),
  INDEX idx_ledger_date (txn_date)
);

CREATE TABLE production_run (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  run_no VARCHAR(20) NULL,
  product_id BIGINT NOT NULL,
  run_date DATE NOT NULL,
  batches DECIMAL(10,3) NOT NULL,
  expected_output DECIMAL(14,3) NOT NULL,
  good_output DECIMAL(14,3) NULL,
  scrap_units DECIMAL(14,3) NOT NULL DEFAULT 0,   -- damaged packaging (pouches) written off
  status VARCHAR(12) NOT NULL,                    -- OPEN, COMPLETED
  yield_variance_pct DECIMAL(8,2) NULL,
  yield_flagged BOOLEAN NOT NULL DEFAULT FALSE,
  material_cost DECIMAL(14,2) NOT NULL DEFAULT 0,
  labour_cost DECIMAL(14,2) NOT NULL DEFAULT 0,
  power_cost DECIMAL(14,2) NOT NULL DEFAULT 0,
  other_cost DECIMAL(14,2) NOT NULL DEFAULT 0,
  total_cost DECIMAL(14,2) NOT NULL DEFAULT 0,
  cost_per_packet DECIMAL(14,4) NULL,
  notes VARCHAR(255) NULL,
  created_by VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  completed_by VARCHAR(50) NULL,
  completed_at TIMESTAMP NULL,
  FOREIGN KEY (product_id) REFERENCES item(id)
);

CREATE TABLE production_line (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  run_id BIGINT NOT NULL,
  item_id BIGINT NOT NULL,
  phase VARCHAR(10) NOT NULL,             -- ISSUE (raw material) or PACKAGING
  planned_qty DECIMAL(14,3) NOT NULL,     -- BOM qty x batches, in base unit
  actual_qty DECIMAL(14,3) NOT NULL,
  variance_pct DECIMAL(8,2) NULL,
  flagged BOOLEAN NOT NULL DEFAULT FALSE,
  rate DECIMAL(14,4) NOT NULL,            -- weighted-average rate at time of issue
  cost DECIMAL(14,2) NOT NULL,
  FOREIGN KEY (run_id) REFERENCES production_run(id),
  FOREIGN KEY (item_id) REFERENCES item(id)
);

CREATE TABLE sales_order (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_no VARCHAR(20) NULL,
  client_uuid VARCHAR(40) NULL UNIQUE,    -- makes offline re-sync idempotent
  customer_id BIGINT NOT NULL,
  salesman_id BIGINT NOT NULL,
  status VARCHAR(12) NOT NULL,            -- SUBMITTED, APPROVED, REJECTED, INVOICED, DISPATCHED, CANCELLED
  notes VARCHAR(255) NULL,
  reject_reason VARCHAR(255) NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  approved_by VARCHAR(50) NULL,
  approved_at TIMESTAMP NULL,
  FOREIGN KEY (customer_id) REFERENCES customer(id),
  FOREIGN KEY (salesman_id) REFERENCES app_user(id)
);

CREATE TABLE sales_order_line (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  item_id BIGINT NOT NULL,
  qty DECIMAL(14,3) NOT NULL,
  rate DECIMAL(14,2) NOT NULL,
  FOREIGN KEY (order_id) REFERENCES sales_order(id),
  FOREIGN KEY (item_id) REFERENCES item(id)
);

CREATE TABLE invoice (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  invoice_no VARCHAR(20) NOT NULL UNIQUE,
  fy VARCHAR(7) NOT NULL,
  seq INT NOT NULL,
  order_id BIGINT NOT NULL,
  customer_id BIGINT NOT NULL,
  invoice_date DATE NOT NULL,
  place_of_supply VARCHAR(2) NOT NULL,
  inter_state BOOLEAN NOT NULL,
  taxable_value DECIMAL(14,2) NOT NULL,
  cgst DECIMAL(14,2) NOT NULL,
  sgst DECIMAL(14,2) NOT NULL,
  igst DECIMAL(14,2) NOT NULL,
  total DECIMAL(14,2) NOT NULL,
  status VARCHAR(12) NOT NULL,            -- POSTED, CANCELLED (never deleted)
  dispatch_status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
  dispatched_at TIMESTAMP NULL,
  created_by VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_invoice_seq (fy, seq),
  FOREIGN KEY (order_id) REFERENCES sales_order(id),
  FOREIGN KEY (customer_id) REFERENCES customer(id)
);

CREATE TABLE invoice_line (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  invoice_id BIGINT NOT NULL,
  item_id BIGINT NOT NULL,
  hsn_code VARCHAR(10) NULL,
  qty DECIMAL(14,3) NOT NULL,
  rate DECIMAL(14,2) NOT NULL,
  taxable DECIMAL(14,2) NOT NULL,
  gst_rate DECIMAL(5,2) NOT NULL,
  cgst DECIMAL(14,2) NOT NULL,
  sgst DECIMAL(14,2) NOT NULL,
  igst DECIMAL(14,2) NOT NULL,
  total DECIMAL(14,2) NOT NULL,
  FOREIGN KEY (invoice_id) REFERENCES invoice(id),
  FOREIGN KEY (item_id) REFERENCES item(id)
);

CREATE TABLE credit_note (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  cn_no VARCHAR(20) NOT NULL UNIQUE,
  fy VARCHAR(7) NOT NULL,
  seq INT NOT NULL,
  invoice_id BIGINT NOT NULL,
  cn_date DATE NOT NULL,
  reason VARCHAR(255) NOT NULL,
  taxable_value DECIMAL(14,2) NOT NULL,
  cgst DECIMAL(14,2) NOT NULL,
  sgst DECIMAL(14,2) NOT NULL,
  igst DECIMAL(14,2) NOT NULL,
  total DECIMAL(14,2) NOT NULL,
  created_by VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_cn_seq (fy, seq),
  FOREIGN KEY (invoice_id) REFERENCES invoice(id)
);

CREATE TABLE payment (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  receipt_no VARCHAR(20) NULL,
  customer_id BIGINT NOT NULL,
  invoice_id BIGINT NULL,                 -- NULL = on-account payment
  pay_date DATE NOT NULL,
  amount DECIMAL(14,2) NOT NULL,
  mode VARCHAR(12) NOT NULL,              -- CASH, UPI, BANK, CHEQUE
  reference VARCHAR(60) NULL,
  created_by VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (customer_id) REFERENCES customer(id),
  FOREIGN KEY (invoice_id) REFERENCES invoice(id)
);

CREATE TABLE audit_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  entity_type VARCHAR(30) NOT NULL,
  entity_id BIGINT NULL,
  action VARCHAR(30) NOT NULL,
  details TEXT NULL,
  username VARCHAR(50) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_audit_entity (entity_type, entity_id)
);
