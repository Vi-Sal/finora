import * as React from "react";
import { cn } from "../../lib/utils";
type ButtonProps = React.ComponentProps<"button"> & {
  variant?: "primary" | "secondary" | "danger";
};
export function Button({
  className,
  variant = "primary",
  ...props
}: ButtonProps) {
  return (
    <button data-slot="button" className={cn(variant, className)} {...props} />
  );
}
