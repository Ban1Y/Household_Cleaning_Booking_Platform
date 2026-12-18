ALTER TABLE t_service_order
  ADD CONSTRAINT fk_order_pending_quote FOREIGN KEY (pending_quote_id) REFERENCES t_order_quote (id),
  ADD CONSTRAINT fk_order_approved_quote FOREIGN KEY (approved_quote_id) REFERENCES t_order_quote (id),
  ADD CONSTRAINT fk_order_ai_parse FOREIGN KEY (ai_parse_id) REFERENCES t_ai_call_log (id);
