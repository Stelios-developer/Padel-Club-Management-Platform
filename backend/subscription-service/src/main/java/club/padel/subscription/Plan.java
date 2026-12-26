package club.padel.subscription;

import jakarta.persistence.*;

@Entity
@Table(name = "plans")
public class Plan {
  @Id
  @Column(length = 30)
  public String code;

  @Column(nullable = false, length = 80)
  public String name;

  @Column(nullable = false)
  public int months;

  @Column(nullable = false)
  public int priceCents;

  protected Plan() {}
}
