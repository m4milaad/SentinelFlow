import { useRef } from "react";
import { RotateCcw } from "lucide-react";
import { Button } from "@/components/ui/button";
import { PLACES, planDemo, WINDOW } from "@/lib/algorithmDemo";
import { canAnimate, gsap, useGSAP } from "@/lib/motion";

const GATE = 240;
const LANE = 28;
const PLACE_Y = 88;
const TRAVEL = 0.4;
const placeX = (place: number) => GATE + (place - (PLACES - 1) / 2) * 30;

const captions: Record<string, string> = {
  "token-bucket": "The squares are tokens. Each request takes one, and they come back one at a time.",
  "leaky-bucket": "The squares are the queue. Requests wait there and leave at a steady pace.",
  "fixed-window": "The squares are the quota. All of it comes back at once when the next window starts.",
  "sliding-window": "The squares are the quota. Each one comes back a full window after it was used.",
};

/** The same traffic for every algorithm: six requests at once, then two late ones. Plays once. */
export const AlgorithmDemo = ({ algorithm }: { algorithm: string }) => {
  const svg = useRef<SVGSVGElement>(null);
  const timeline = useRef<gsap.core.Timeline>(null);
  const requests = planDemo(algorithm);
  const tokens = algorithm === "token-bucket";
  const queue = algorithm === "leaky-bucket";

  useGSAP(
    () => {
      if (!canAnimate()) return;
      const dots = gsap.utils.toArray<SVGElement>("[data-dot]");
      const fills = gsap.utils.toArray<SVGElement>("[data-fill]");
      const full = { scale: 1, opacity: 1, duration: 0.2 };
      const empty = { scale: 0.3, opacity: 0, duration: 0.2 };
      const tl = gsap.timeline({ delay: 0.3 });

      gsap.set(fills, { transformOrigin: "50% 50%", ...(tokens ? full : empty), duration: 0 });
      if (algorithm === "fixed-window") {
        tl.fromTo("[data-window]", { scaleX: 0 }, { scaleX: 1, duration: WINDOW, ease: "none", repeat: 1 }, TRAVEL);
      }
      requests.forEach(({ at, place, freeAt }, i) => {
        const arrived = at + TRAVEL;
        tl.fromTo(dots[i], { x: -10, y: LANE }, { x: GATE, duration: TRAVEL, ease: "none" }, at);
        if (place === null) {
          tl.set(dots[i], { attr: { class: "fill-denied" } }, arrived)
            .to(dots[i], { x: GATE - 70, y: 140, opacity: 0, duration: 0.6, ease: "power2.in" }, arrived);
          return;
        }
        tl.to(fills[place], tokens ? empty : full, arrived).to(fills[place], tokens ? full : empty, freeAt + TRAVEL);
        if (queue) {
          tl.to(dots[i], { x: placeX(place), y: PLACE_Y, duration: 0.2 }, arrived)
            .to(dots[i], { y: LANE, duration: 0.2 }, freeAt + TRAVEL);
        }
        tl.to(dots[i], { x: 490, duration: TRAVEL, ease: "none" }, queue ? freeAt + TRAVEL + 0.2 : arrived);
      });
      timeline.current = tl;
    },
    { scope: svg, dependencies: [algorithm], revertOnUpdate: true },
  );

  if (!canAnimate()) return null; // The steps below say the same
  return (
    <figure className="rounded-xl bg-muted/50 p-4">
      <svg ref={svg} viewBox="0 0 480 130" className="w-full" aria-hidden="true">
        <rect className="fill-border" x={0} y={LANE - 0.5} width={480} height={1} />
        {Array.from({ length: PLACES }, (_, place) => (
          <g key={place}>
            <rect
              className="fill-none stroke-input"
              x={placeX(place) - 11}
              y={PLACE_Y - 11}
              width={22}
              height={22}
              rx={5}
            />
            <rect
              data-fill
              className="fill-muted-foreground"
              x={placeX(place) - 8}
              y={PLACE_Y - 8}
              width={16}
              height={16}
              rx={3}
            />
          </g>
        ))}
        {algorithm === "fixed-window" && (
          <rect data-window className="fill-muted-foreground" x={GATE - 56} y={112} width={112} height={3} />
        )}
        {requests.map(({ at }) => (
          <circle key={at} data-dot className="fill-allowed" cx={0} cy={0} r={6} transform={`translate(-10 ${LANE})`} />
        ))}
      </svg>
      <figcaption className="flex items-center justify-between gap-4 text-sm text-muted-foreground">
        {captions[algorithm]} Red requests are rejected.
        <Button variant="ghost" size="sm" onClick={() => timeline.current?.restart()}>
          <RotateCcw aria-hidden="true" /> Play again
        </Button>
      </figcaption>
    </figure>
  );
};
