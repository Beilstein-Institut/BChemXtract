/*
 * Copyright (c) 2025-2030 Beilstein-Institut
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package org.beilstein.chemxtract.cdx;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Physical or chemical property that corresponds to a group of atoms or bonds. */
public class CDChemicalProperty implements Serializable {

  private List<Object> basisObjects;
  private List<Integer> types = new ArrayList<>();
  private Object display;
  private boolean active = false;

  public List<Object> getBasisObjects() {
    return basisObjects == null ? null : Collections.unmodifiableList(basisObjects);
  }

  public void setBasisObjects(List<Object> basisObjects) {
    this.basisObjects = basisObjects == null ? null : new ArrayList<>(basisObjects);
  }

  /**
   * Returns the property type codes. ChemDraw stores one code per value shown in the property box,
   * so a box showing formula and exact mass has two codes.
   *
   * @return the type codes, unmodifiable and possibly empty
   */
  public List<Integer> getTypes() {
    return Collections.unmodifiableList(types);
  }

  public void setTypes(List<Integer> types) {
    this.types = types == null ? new ArrayList<>() : new ArrayList<>(types);
  }

  /**
   * Returns the first type code.
   *
   * @return the first type code, or 0 if there is none
   */
  public long getType() {
    return types.isEmpty() ? 0 : types.get(0);
  }

  /**
   * Replaces the type codes with this single code.
   *
   * @param type the type code
   */
  public void setType(long type) {
    setTypes(List.of((int) type));
  }

  public Object getDisplay() {
    return display;
  }

  public void setDisplay(Object display) {
    this.display = display;
  }

  public boolean isActive() {
    return active;
  }

  public void setActive(boolean active) {
    this.active = active;
  }
}
