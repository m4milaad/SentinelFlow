import { gsap } from "gsap";
import { useGSAP } from "@gsap/react";

gsap.registerPlugin(useGSAP);

/** False for people who asked their system for less motion. GSAP does not look at that setting itself. */
export const canAnimate = () => !window.matchMedia("(prefers-reduced-motion: reduce)").matches;

export { gsap, useGSAP };
