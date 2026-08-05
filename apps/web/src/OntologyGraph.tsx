import { useEffect, useRef } from "react";
import cytoscape from "cytoscape";
import type { Graph } from "./api";

const colors: Record<string, string> = {
  Project: "#d5f05f",
  Person: "#77b9ff",
  Artifact: "#f7b267",
  TaskCandidate: "#d8a4ff",
  Task: "#4fd29c",
  SchedulePlan: "#ff7a7a",
  TimeBlock: "#f8df80",
  Capability: "#9ad7b4",
  CapabilityClaim: "#6eb6a2",
  CapabilityRequirement: "#c9e7d4",
  ProjectMembership: "#9fc8ef",
};

export default function OntologyGraph({
  graph,
  focusUri,
  onSelect,
}: {
  graph: Graph;
  focusUri?: string;
  onSelect?: (uri: string) => void;
}) {
  const container = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!container.current) return;
    const instance = cytoscape({
      container: container.current,
      elements: [
        ...graph.nodes.map((node) => ({ data: node, classes: node.uri === focusUri ? "focused" : "" })),
        ...graph.edges.map((edge) => ({ data: edge })),
      ],
      layout: { name: "breadthfirst", animate: false, padding: 28, spacingFactor: 1.2 },
      style: [
        {
          selector: "node",
          style: {
            label: "",
            "background-color": (element) => colors[element.data("type")] ?? "#d8dedb",
            color: "#14251d",
            "font-size": "10px",
            "font-weight": 600,
            "text-wrap": "wrap",
            "text-max-width": "85px",
            width: 42,
            height: 42,
            "border-width": 2,
            "border-color": "#13231b",
          },
        },
        {
          selector: "node.focused, node:selected",
          style: {
            label: "data(label)",
            width: 50,
            height: 50,
            "border-width": 4,
            "text-valign": "top",
            "text-margin-y": -8,
          },
        },
        {
          selector: "edge",
          style: {
            width: 1.4,
            "line-color": "#9ca9a2",
            "target-arrow-color": "#9ca9a2",
            "target-arrow-shape": "triangle",
            "curve-style": "bezier",
          },
        },
      ],
    });
    instance.on("tap", "node", (event) => onSelect?.(event.target.data("uri")));
    return () => instance.destroy();
  }, [graph, focusUri, onSelect]);

  return <div className="graph-canvas" ref={container} />;
}
