import { useEffect, useRef, type ReactNode } from "react";

/** Mount with the loaded hero so its ref is available after the skeleton. */
export function HomeFeatureMotion({ children }: { children: ReactNode }) {
  const featureRef = useRef<HTMLElement>(null);

  useEffect(() => {
    const mountedFeature = featureRef.current;
    if (!mountedFeature) return;
    const feature = mountedFeature;

    const motionAllowed = window.matchMedia(
      "(prefers-reduced-motion: no-preference) and (hover: hover) and (pointer: fine)",
    );
    let frame: number | undefined;
    let pointerX = 0;
    let pointerY = 0;

    function reset() {
      if (frame !== undefined) window.cancelAnimationFrame(frame);
      frame = undefined;
      feature.style.removeProperty("--studio-pointer-x");
      feature.style.removeProperty("--studio-pointer-y");
    }

    function move(event: PointerEvent) {
      if (!motionAllowed.matches || event.pointerType !== "mouse") return;
      pointerX = event.clientX;
      pointerY = event.clientY;
      if (frame !== undefined) return;
      frame = window.requestAnimationFrame(() => {
        frame = undefined;
        const bounds = feature.getBoundingClientRect();
        if (!bounds.width || !bounds.height) return;
        const x = Math.max(-1, Math.min(1, ((pointerX - bounds.left) / bounds.width - 0.5) * 2));
        const y = Math.max(-1, Math.min(1, ((pointerY - bounds.top) / bounds.height - 0.5) * 2));
        feature.style.setProperty("--studio-pointer-x", x.toFixed(3));
        feature.style.setProperty("--studio-pointer-y", y.toFixed(3));
      });
    }

    feature.addEventListener("pointermove", move, { passive: true });
    feature.addEventListener("pointerleave", reset);
    feature.addEventListener("pointercancel", reset);
    motionAllowed.addEventListener("change", reset);
    window.addEventListener("blur", reset);
    document.addEventListener("visibilitychange", reset);
    return () => {
      reset();
      feature.removeEventListener("pointermove", move);
      feature.removeEventListener("pointerleave", reset);
      feature.removeEventListener("pointercancel", reset);
      motionAllowed.removeEventListener("change", reset);
      window.removeEventListener("blur", reset);
      document.removeEventListener("visibilitychange", reset);
    };
  }, []);

  return (
    <section
      ref={featureRef}
      className="studio-feature studio-reveal"
      aria-labelledby="studio-feature-title"
    >
      {children}
    </section>
  );
}
