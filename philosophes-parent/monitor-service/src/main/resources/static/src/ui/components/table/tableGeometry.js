/**
 * Géométrie de la table ronde. Aucune dépendance au DOM : calculs purs.
 * La zone de travail fait 480x480 px ; les rayons sont en % de cette zone.
 * La table visuelle fait 260x260 px (bord à ~27 % du centre).
 */
export const RADIUS = Object.freeze({
  AVATAR: 35, // extérieur de la table
  PLATE: 20,  // posé sur la table
  FORK: 20,   // même cercle que les assiettes, donc pile entre deux assiettes
});

/** En dessous de ce x (en %), l'avatar est à gauche : sa bulle passe à gauche, retournée. */
export const LEFT_SIDE_THRESHOLD = 49;

/** Angle 0 = en haut, sens horaire. Retourne des coordonnées en % de la zone. */
export function polarToPercent(radius, angleDeg) {
  const rad = (angleDeg - 90) * (Math.PI / 180);
  return {
    x: 50 + radius * Math.cos(rad),
    y: 50 + radius * Math.sin(rad),
  };
}

export const isLeftSide = (x) => x < LEFT_SIDE_THRESHOLD;
