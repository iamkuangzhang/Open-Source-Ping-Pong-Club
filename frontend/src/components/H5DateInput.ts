import { defineComponent, h } from 'vue'
import { isCalendarDate } from '../utils/beijingTime'

// Render a real HTML input rather than letting the uni-app template compiler wrap it.
export default defineComponent({
  name: 'H5DateInput',
  props: {
    value: { type: String, required: true },
    label: { type: String, required: true },
    disabled: Boolean,
  },
  emits: { select: (_value: string) => true },
  setup(props, { emit }) {
    function update(event: Event) {
      const value = (event.currentTarget as HTMLInputElement).value
      emit('select', isCalendarDate(value) ? value : '')
    }

    return () => h('input', {
      type: 'date',
      value: isCalendarDate(props.value) ? props.value : '',
      disabled: props.disabled,
      'aria-label': props.label,
      onInput: update,
      onChange: update,
    })
  },
})
