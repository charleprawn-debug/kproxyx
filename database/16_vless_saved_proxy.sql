-- Enable VLESS saved profiles on installations that already ran migration 08.
ALTER TABLE public.user_saved_proxies DROP CONSTRAINT IF EXISTS user_saved_proxies_protocol_check;
ALTER TABLE public.user_saved_proxies ADD CONSTRAINT user_saved_proxies_protocol_check
  CHECK (protocol IN ('http', 'socks5', 'vless'));
