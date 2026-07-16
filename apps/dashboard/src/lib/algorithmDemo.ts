/** Six requests at once, then two late ones. In seconds. */
const ARRIVALS = [0.2, 0.32, 0.44, 0.56, 0.68, 0.8, 1.8, 2.4];
export const PLACES = 4;
export const WINDOW = 1.7;
const ONE_EVERY = 0.7;

export interface DemoRequest {
  at: number;
  /** Null: rejected, every place was taken */
  place: number | null;
  freeAt: number;
}

/** When each algorithm lets a request through, and when its place is free again. */
export const planDemo = (algorithm: string): DemoRequest[] => {
  const freeAt = Array<number>(PLACES).fill(0);
  let last = 0;
  return ARRIVALS.map((at) => {
    const place = freeAt.findIndex((free) => free <= at);
    if (place < 0) return { at, place: null, freeAt: at };
    if (algorithm === "fixed-window") {
      freeAt[place] = (Math.floor(at / WINDOW) + 1) * WINDOW;
    } else if (algorithm === "sliding-window") {
      freeAt[place] = at + WINDOW;
    } else {
      last = Math.max(at, last) + ONE_EVERY;
      freeAt[place] = last;
    }
    return { at, place, freeAt: freeAt[place] };
  });
};
