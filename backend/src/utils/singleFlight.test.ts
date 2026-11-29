import { SingleFlight } from './singleFlight';

describe('overlapping reads', () => {
  it('shares a burst and releases its completed value', async () => {
    const reads = new SingleFlight<string, number>();
    let finish!: (value: number) => void;
    const read = jest.fn(() => new Promise<number>((resolve) => { finish = resolve; }));
    const requests = Array.from({ length: 20 }, () => reads.run('same-session', read));
    await Promise.resolve();
    expect(read).toHaveBeenCalledTimes(1);
    finish(42);
    expect(await Promise.all(requests)).toEqual(Array(20).fill(42));
    expect(await reads.run('same-session', async () => 99)).toBe(99);
  });

  it('isolates accounts and resources', async () => {
    const reads = new SingleFlight<string, string>();
    expect(await Promise.all([
      reads.run('account-a:wallet', async () => 'a'),
      reads.run('account-b:wallet', async () => 'b'),
      reads.run('account-a:plans', async () => 'plans'),
    ])).toEqual(['a', 'b', 'plans']);
  });

  it('shares failures without retaining them', async () => {
    const reads = new SingleFlight<string, number>();
    const failure = new Error('temporary failure');
    const read = jest.fn(async () => { throw failure; });
    const first = reads.run('resource', read);
    const second = reads.run('resource', read);
    await expect(first).rejects.toBe(failure);
    await expect(second).rejects.toBe(failure);
    expect(read).toHaveBeenCalledTimes(1);
    expect(await reads.run('resource', async () => 7)).toBe(7);
  });

  it('releases synchronous throws too', async () => {
    const reads = new SingleFlight<string, number>();
    await expect(reads.run('key', () => { throw new Error('sync'); })).rejects.toThrow('sync');
    expect(await reads.run('key', async () => 1)).toBe(1);
  });
});
