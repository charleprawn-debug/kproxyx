import express from 'express';
import request from 'supertest';

const mockGetUser = jest.fn();
const mockProfile = jest.fn();
jest.mock('../utils/supabase', () => ({
  supabaseAdmin: {
    auth: { getUser: (...args: unknown[]) => mockGetUser(...args) },
    from: () => {
      const chain: any = {};
      chain.select = () => chain;
      chain.eq = () => chain;
      chain.maybeSingle = () => mockProfile();
      return chain;
    },
  },
}));

import { requireAuth } from './auth';

const app = express();
app.get('/', requireAuth, (req, res) => res.json({ id: req.user?.id, role: req.user?.role }));
app.use((_err: Error, _req: express.Request, res: express.Response, _next: express.NextFunction) => {
  res.status(503).json({ error: 'unavailable' });
});

beforeEach(() => {
  jest.clearAllMocks();
  mockGetUser.mockResolvedValue({ data: { user: { id: 'auth-a' } }, error: null });
  mockProfile.mockResolvedValue({ data: { id: 'account-a', email: 'a@example.invalid', role: 'customer' }, error: null });
});

it('does not cache credentials or private responses', async () => {
  const response = await request(app).get('/').set('Authorization', 'Bearer session-a').expect(200);
  expect(response.headers['cache-control']).toContain('no-store');
  expect(response.headers.vary).toMatch(/Authorization/);
  expect(response.body).toEqual({ id: 'account-a', role: 'customer' });
});

it('revalidates sequential requests including changed roles and revocation', async () => {
  await request(app).get('/').set('Authorization', 'Bearer session-a').expect(200);
  mockProfile.mockResolvedValueOnce({ data: { id: 'account-a', role: 'support' }, error: null });
  const changed = await request(app).get('/').set('Authorization', 'Bearer session-a').expect(200);
  expect(changed.body.role).toBe('support');
  mockGetUser.mockResolvedValueOnce({ data: { user: null }, error: new Error('revoked') });
  await request(app).get('/').set('Authorization', 'Bearer session-a').expect(401);
  expect(mockGetUser).toHaveBeenCalledTimes(3);
});

it('keeps unauthorized responses private too', async () => {
  const response = await request(app).get('/').expect(401);
  expect(response.headers['cache-control']).toContain('no-store');
  expect(mockGetUser).not.toHaveBeenCalled();
});

it('fails closed when the profile is missing', async () => {
  mockProfile.mockResolvedValueOnce({ data: null, error: null });
  await request(app).get('/').set('Authorization', 'Bearer session-a').expect(403);
});

it('handles provider exceptions and permits an independent later retry', async () => {
  mockGetUser.mockRejectedValueOnce(new Error('temporary outage'));
  await request(app).get('/').set('Authorization', 'Bearer session-a').expect(503);
  await request(app).get('/').set('Authorization', 'Bearer session-a').expect(200);
});
