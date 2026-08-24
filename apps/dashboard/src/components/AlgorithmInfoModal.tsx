import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { AlgorithmDemo } from "@/components/AlgorithmDemo";
import { algorithms, retryAfterNote, type AlgorithmInfo } from "@/lib/algorithmInfo";
import { algorithmName } from "@/lib/format";
import type { AlgorithmType } from "@/types/algorithms";

const Heading = ({ children }: { children: string }) => (
  <h4 className="font-semibold mb-3 text-foreground">{children}</h4>
);

const Points = ({ title, items }: { title: string; items: string[] }) => (
  <div>
    <Heading>{title}</Heading>
    <ul className="space-y-2 text-sm text-muted-foreground">
      {items.map((item) => (
        <li key={item} className="flex gap-2">
          <span className="flex-shrink-0" aria-hidden="true">
            •
          </span>
          <span>{item}</span>
        </li>
      ))}
    </ul>
  </div>
);

const Details = ({ info }: { info: AlgorithmInfo }) => (
  <>
    <div>
      <Heading>How it works</Heading>
      <ol className="list-decimal list-inside space-y-2 text-sm text-muted-foreground">
        {info.howItWorks.map((step) => (
          <li key={step}>{step}</li>
        ))}
      </ol>
    </div>
    <div className="grid md:grid-cols-2 gap-6">
      <Points title="Advantages" items={info.pros} />
      <Points title="Disadvantages" items={info.cons} />
    </div>
    <Points title="Good for" items={info.bestFor} />
    <div>
      <Heading>With Redis</Heading>
      <p className="text-sm text-muted-foreground">{info.redis}</p>
    </div>
    <div>
      <Heading>Retry-after</Heading>
      <p className="text-sm text-muted-foreground">
        {info.retryAfter} {retryAfterNote}
      </p>
    </div>
  </>
);

/** What one algorithm does. Open while an algorithm is given. */
export function AlgorithmInfoModal({ algorithm, onClose }: { algorithm: AlgorithmType | null; onClose: () => void }) {
  if (!algorithm) return null;
  const info = algorithms[algorithm];

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-w-3xl max-h-[90vh] grid-rows-[auto_minmax(0,1fr)]">
        <DialogHeader>
          <DialogTitle>{algorithmName(algorithm)}</DialogTitle>
          <DialogDescription>{info.description}</DialogDescription>
        </DialogHeader>
        {/* Focusable, so the keyboard can scroll it */}
        <div className="space-y-6 overflow-y-auto pr-4" tabIndex={0}>
          {algorithm !== "composite" && <AlgorithmDemo algorithm={algorithm} />}
          <Details info={info} />
        </div>
      </DialogContent>
    </Dialog>
  );
}
