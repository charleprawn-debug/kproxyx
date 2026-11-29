import { Request, Response, NextFunction } from 'express';
import { localizeEnglishMessage } from '../utils/errorMessages';
import { supabaseAdmin } from '../utils/supabase';
import { createHash } from 'crypto';
import { SingleFlight } from '../utils/singleFlight';

declare global { namespace Express { interface Request { user?: { id: string; authId: string; email?: string; role: string }; } } }
type Identity = { status: 200; user: NonNullable<Request['user']> } | { status: 401 } | { status: 403 };
const identityReads = new SingleFlight<string, Identity>();

export async function requireAuth(req: Request, res: Response, next: NextFunction) {
  // Responses can include proxy credentials, balances and subscription data.
  res.setHeader('Cache-Control', 'private, no-store');
  res.vary('Authorization');
  const header = req.header('authorization');
  if (!header?.startsWith('Bearer ')) return res.status(401).json({ error: { code: 'UNAUTHORIZED', message: localizeEnglishMessage(req, res, 'Bearer token required') } });
  const token = header.slice(7);
  try {
    // One verification for overlapping requests with the SAME token, without
    // storing the bearer token as a map key or retaining a completed decision.
    const identity = await identityReads.run(createHash('sha256').update(token).digest('hex'), async (): Promise<Identity> => {
      const { data: { user }, error } = await supabaseAdmin.auth.getUser(token);
      if (error || !user) return { status: 401 };
      const profile = await supabaseAdmin.from('users').select('id,auth_id,email,role').eq('auth_id', user.id).maybeSingle();
      if (profile.error || !profile.data) return { status: 403 };
      return { status: 200, user: { id: profile.data.id, authId: user.id, email: profile.data.email, role: profile.data.role } };
    });
    if (identity.status === 401) return res.status(401).json({ error: { code: 'UNAUTHORIZED', message: localizeEnglishMessage(req, res, 'Invalid or expired token') } });
    if (identity.status === 403) return res.status(403).json({ error: { code: 'PROFILE_REQUIRED', message: localizeEnglishMessage(req, res, 'User profile not found') } });
    req.user = { ...identity.user };
    return next();
  } catch (error) {
    return next(error);
  }
}
export function requireRole(...roles: string[]) { return (req: Request, res: Response, next: NextFunction) => { if (!req.user || !roles.includes(req.user.role)) return res.status(403).json({ error: { code: 'FORBIDDEN', message: localizeEnglishMessage(req, res, 'Insufficient permissions') } }); next(); }; }
