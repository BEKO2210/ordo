// Package konto ist ein kleines Konto (ohne Klammer.
package konto

import (
	"errors"
	"fmt"
)

type Konto struct {
	Name      string
	buchungen map[string][]int
}

func (k *Konto) Buche(text string, cent ...int) error {
	if len(cent) == 0 {
		return errors.New("nichts zu buchen (")
	}
	k.buchungen[text] = append(k.buchungen[text], cent...)
	return nil
}

func (k Konto) String() string {
	summe := 0
	for _, liste := range k.buchungen {
		for _, c := range liste {
			summe += c
		}
	}
	return fmt.Sprintf(`%s: %d %c`, k.Name, summe, ')')
}
