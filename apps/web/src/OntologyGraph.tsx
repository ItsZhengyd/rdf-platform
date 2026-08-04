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
};

export default function OntologyGraph({ graph }: { graph: Graph }) {
  const container = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!container.current) return;
    const instance = cytoscape({
      container: container.current,
      elements: [
        ...graph.nodes.map((node) => ({ data: node })),
        ...graph.edges.map((edge) => ({ data: edge })),
      ],
      layout: { name: "cose", animate: false, padding: 28 },
      style: [
        {
          selector: "node",
          style: {
            label: "data(label)",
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
          selector: "edge",
          style: {
            width: 1.4,
            "line-color": "#9ca9a2",
            "target-arrow-color": "#9ca9a2",
            "target-arrow-shape": "triangle",
            "curve-style": "bezier",
            label: "data(relation)",
            "font-size": "7px",
            color: "#69736d",
            "text-background-color": "#f6f5ee",
            "text-background-opacity": 0.8,
          },
        },
      ],
    });
    return () => instance.destroy();
  }, [graph]);

  return <div className="graph-canvas" ref={container} />;
}
