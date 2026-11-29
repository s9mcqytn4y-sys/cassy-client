"use client";

export type StateIllustrationKind =
  | "notFound"
  | "offline"
  | "maintenance"
  | "paymentFailed"
  | "sessionExpired"
  | "refund"
  | "empty"
  | "error";

const ILLUSTRATION_PATHS: Record<StateIllustrationKind, string> = {
  notFound: "/brand/states/state-404.svg",
  offline: "/brand/states/state-offline.svg",
  maintenance: "/brand/states/state-503.svg",
  paymentFailed: "/brand/states/state-503.svg",
  sessionExpired: "/brand/states/state-expired.svg",
  refund: "/brand/states/state-refund.svg",
  empty: "/brand/states/state-empty-cart.svg",
  error: "/brand/states/state-503.svg"
};

/** Transparent-background editorial SVG illustration for empty, offline, 503, 404, expired, or refund states. */
export function StateIllustration({
  kind,
  width = 144,
  height = 108,
  className = ""
}: {
  kind: StateIllustrationKind;
  width?: number;
  height?: number;
  className?: string;
}) {
  return (
    <img
      src={ILLUSTRATION_PATHS[kind]}
      alt=""
      width={width}
      height={height}
      aria-hidden="true"
      className={`mx-auto h-auto select-none object-contain ${className}`.trim()}
    />
  );
}
