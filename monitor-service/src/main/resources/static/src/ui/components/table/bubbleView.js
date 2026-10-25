/** Bulle de pensée, placée à l'extérieur de l'avatar ; retournée quand l'avatar est à gauche. */
export function bubbleHtml({ stateImg, flipped }) {
  const side = flipped ? 'right-full mr-0.5' : 'left-full ml-0.5';
  const mirror = flipped ? 'scale-x-[-1]' : '';
  return `
    <div class="absolute -top-6 ${side} w-12 h-12 z-10 drop-shadow-md">
      <img src="assets/state-${stateImg}.png" class="w-full h-full object-contain ${mirror}">
    </div>
  `;
}
