import {definePreset} from '@primeuix/themes';
import Aura from '@primeuix/themes/aura';

/** A PrimeNG button severity in one of the status colours of `styles.css`. */
const status = (name: string) => {
  const color = `var(--${name})`;
  const pressed = `color-mix(in srgb, ${color}, var(--text) 18%)`;
  const soft = {hoverBackground: `var(--${name}-bg)`, activeBackground: `var(--${name}-bg)`, color};
  return {
    root: {
      background: color,
      hoverBackground: pressed,
      activeBackground: pressed,
      borderColor: color,
      hoverBorderColor: pressed,
      activeBorderColor: pressed,
      color: 'var(--on-primary)',
      hoverColor: 'var(--on-primary)',
      activeColor: 'var(--on-primary)',
      focusRing: {color, shadow: 'none'},
    },
    outlined: {...soft, borderColor: color},
    text: soft,
  };
};

const success = status('success');
const warn = status('warn');
const danger = status('danger');

const message = (name: string) => ({
  background: `var(--${name}-bg)`,
  borderColor: `var(--${name}-border)`,
  color: `var(--${name})`,
  shadow: 'none',
});

/**
 * PrimeNG's Aura theme with the colours of `styles.css`. Every value is one of its tokens, so a theme change there
 * changes PrimeNG's components too, and this preset needs no dark version of its own.
 */
export const OpiraPreset = definePreset(Aura, {
  semantic: {
    primary: {
      50: 'var(--primary-soft)',
      100: 'var(--primary-soft)',
      200: 'var(--outline)',
      300: 'var(--primary)',
      400: 'var(--primary)',
      500: 'var(--primary)',
      600: 'var(--primary-hover)',
      700: 'var(--on-primary-soft)',
      800: 'var(--on-primary-soft)',
      900: 'var(--on-primary-soft)',
      950: 'var(--on-primary-soft)',
    },
    colorScheme: {
      light: {
        surface: {
          0: 'var(--surface)',
          50: 'var(--background)',
          100: 'var(--surface-soft)',
          200: 'var(--border)',
          300: 'var(--outline)',
          400: 'var(--outline)',
          500: 'var(--muted)',
          600: 'var(--muted)',
          700: 'var(--text-secondary)',
          800: 'var(--text)',
          900: 'var(--text)',
          950: 'var(--text)',
        },
        primary: {
          color: 'var(--primary)',
          contrastColor: 'var(--on-primary)',
          hoverColor: 'var(--primary-hover)',
          activeColor: 'var(--primary-active)',
        },
        mask: {background: 'var(--scrim)'},
        formField: {color: 'var(--text)', invalidBorderColor: 'var(--danger)', invalidPlaceholderColor: 'var(--danger)'},
        text: {color: 'var(--text)', hoverColor: 'var(--text)'},
        content: {background: 'var(--glass-bg-strong)'},
        overlay: {
          select: {background: 'var(--surface-raised)'},
          popover: {background: 'var(--surface-raised)'},
          modal: {background: 'var(--surface-raised)'},
        },
      },
    },
  },
  components: {
    button: {
      colorScheme: {
        light: {
          root: {success: success.root, warn: warn.root, danger: danger.root},
          outlined: {success: success.outlined, warn: warn.outlined, danger: danger.outlined},
          text: {success: success.text, warn: warn.text, danger: danger.text},
        },
      },
    },
    message: {
      colorScheme: {
        light: {
          info: {
            background: 'var(--primary-soft)',
            borderColor: 'var(--primary-line)',
            color: 'var(--on-primary-soft)',
            shadow: 'none',
          },
          success: message('success'),
          warn: message('warn'),
          error: message('danger'),
        },
      },
    },
  },
});
