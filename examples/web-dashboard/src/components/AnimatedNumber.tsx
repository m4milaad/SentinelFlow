import { useRef } from "react";
import { canAnimate, gsap, useGSAP } from "@/lib/motion";

interface AnimatedNumberProps {
  value: number;
  format: (value: number) => string;
}

/** Counts from the previous value to the new one, so a change is noticed. */
export const AnimatedNumber = ({ value, format }: AnimatedNumberProps) => {
  const span = useRef<HTMLSpanElement>(null);
  const shown = useRef({ value });

  useGSAP(
    () => {
      if (shown.current.value === value) return;
      const show = () => {
        if (span.current) span.current.textContent = format(shown.current.value);
      };
      const duration = canAnimate() ? 0.7 : 0;
      gsap.to(shown.current, { value, duration, ease: "power2.out", overwrite: true, onUpdate: show });
      show(); // React has already written the new value
    },
    { dependencies: [value] },
  );

  return <span ref={span}>{format(value)}</span>;
};
