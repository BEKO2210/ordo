# Picture editor after removing two objects

Manual regression for the Galaxy S21 Ultra. Use a disposable picture in Pictures/OrdoKiTest.
Repeat on a small phone with large text, in landscape with the panel beside and below the picture, and on a tablet.

1. Scroll down in the picture list, note the visible row, open the picture and edit it. In the new design open Remove object.
   Check that Remove is visible and disabled. With TalkBack check the empty selection, then turn TalkBack off to paint.
   Compare the photo edges and a fixed landmark before painting, after the first stroke, after marking a second object
   and after Clear. The same coordinates must still hit the landmark. Check that Remove becomes enabled, TalkBack
   reports the selection, and Clear restores the initial state. Repeat for Cut out and Remove background with a
   selection and Clear, and for Remove spots and Only a part › Brush with a stroke and Undo. Check that the brush
   adjustments are visible before painting and the panel and photo edges stay fixed even during preview updates.
2. Remove both objects. Check Back still offers to save or discard, cancel that dialog, then double-tap Save.
   Expect one new file, an unchanged original, and the result without a confirmation. Rotate and check the same result.
3. With a bright system accent, check the result, the first-use download question, progress, cancellation and a
   download failure in both designs. Check the dark surface and violet accent, including the progress indicator.
4. Check the thumbnail against the saved picture, its name and the localized location (German “Bilder › OrdoKiTest”).
   Share must offer the copy. Cancel sharing and tap Done to return to the same list position. Repeat the edit
   and choose View to check that the viewer opens the new copy.
