function updateSpellChoices(form) {
    const selected = new Set(
        [...form.querySelectorAll('input[name="targetIds"]:checked')].map(input => input.value)
    );
    for (const group of form.querySelectorAll('optgroup[data-spell-target]')) {
        group.disabled = !selected.has(group.dataset.spellTarget);
        group.hidden = group.disabled;
    }
    for (const select of form.querySelectorAll('select[name="conditionKey"], select[name="effectId"]')) {
        if (select.selectedOptions[0]?.parentElement.disabled) {
            select.selectedIndex = 0;
        }
    }
}

function refreshSpellChoices(root) {
    for (const form of root.querySelectorAll('form')) {
        if (form.querySelector('optgroup[data-spell-target]')) {
            updateSpellChoices(form);
        }
    }
}

document.addEventListener('change', event => {
    if (event.target.matches('input[name="targetIds"]')) {
        updateSpellChoices(event.target.form);
    }
});
document.addEventListener('DOMContentLoaded', () => refreshSpellChoices(document));
document.addEventListener('htmx:afterSwap', () => refreshSpellChoices(document));
