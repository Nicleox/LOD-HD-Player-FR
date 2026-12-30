"""Trace le titre du launcher en géométrie WPF, à partir de la police libre Cinzel (SIL OFL 1.1), qui n'est pas incluse.

python3 tools/french/images/titre.py Cinzel[wght].ttf    écrit les lignes à mettre dans launcher/Style.xaml
"""
import sys

from fontTools.misc.transform import Transform
from fontTools.pens.basePen import BasePen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont


class Traits(BasePen):
    def __init__(self, glyphes):
        super().__init__(glyphes)
        self.traits = []

    def _ajoute(self, lettre, *points):
        self.traits.append(lettre + " ".join(f"{x:.1f},{y:.1f}".replace(".0", "") for x, y in points))

    def _moveTo(self, p): self._ajoute("M", p)
    def _lineTo(self, p): self._ajoute("L", p)
    def _qCurveToOne(self, a, p): self._ajoute("Q", a, p)
    def _curveToOne(self, a, b, p): self._ajoute("C", a, b, p)
    def _closePath(self): self.traits.append("Z")


def tracer(police, texte, corps, x, base, ecart):
    """Rend la géométrie du texte et l'abscisse de fin. `ecart` : espace ajouté entre les lettres."""
    glyphes = police.getGlyphSet(); noms = police.getBestCmap(); k = corps / police["head"].unitsPerEm
    crayon = Traits(glyphes)
    for c in texte:
        g = glyphes[noms[ord(c)]]
        g.draw(TransformPen(crayon, Transform(k, 0, 0, -k, x, base)))
        x += g.width * k + ecart
    return "".join(crayon.traits), x - ecart


def main():
    def grasse(poids): return instantiateVariableFont(TTFont(sys.argv[1]), {"wght": poids})
    haut, fin_haut = tracer(grasse(600), "The Legend of", 36, 3, 34, 2.2)
    bas, fin_bas = tracer(grasse(800), "Dragoon", 92, 0, 122, 1.5)
    print(f"<!-- haut : {fin_haut:.0f} de large, bas : {fin_bas:.0f} -->", file=sys.stderr)
    # F1 : règle de remplissage « non nulle », celle des polices.
    print(f'  <Geometry x:Key="TitreHaut">F1 {haut}</Geometry>\n  <Geometry x:Key="TitreBas">F1 {bas}</Geometry>')


if __name__ == "__main__":
    main()
