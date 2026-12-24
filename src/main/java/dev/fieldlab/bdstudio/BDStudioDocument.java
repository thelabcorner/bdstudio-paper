package dev.fieldlab.bdstudio;

import java.util.List;

/** Parsed, server-independent BDStudio content. Matrix values use BDStudio's 16-number row-major form. */
public record BDStudioDocument(List<Node> roots) {
    public BDStudioDocument { roots = List.copyOf(roots); }
    public record Node(boolean collection, boolean block, String name, String text, String color,
                       float alpha, float[] matrix, List<Node> children) {
        public Node { matrix = matrix.clone(); children = List.copyOf(children); }
        @Override public float[] matrix() { return matrix.clone(); }
    }
}
