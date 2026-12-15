"""Read models for the recommendation service."""
from alembic import op

revision = "0006"
down_revision = "0005"


def upgrade() -> None:
    op.execute("""
        CREATE VIEW public.recommendation_candidates AS
        SELECT e.id AS event_id, e.event_date AS starts_at,
               ARRAY(SELECT ec.category_id::bigint FROM public.event_categories ec
                     WHERE ec.event_id = e.id) AS category_ids
        FROM public.events e
        WHERE e.status = 'SCHEDULED' AND e.event_date >= CURRENT_TIMESTAMP
    """)
    op.execute("""
        CREATE VIEW public.recommendation_user_stats AS
        SELECT b.user_id, ec.category_id, count(*) AS visit_count
        FROM public.bookings b
        JOIN public.event_categories ec ON ec.event_id = b.event_id
        WHERE b.status = 'ATTENDED'
        GROUP BY b.user_id, ec.category_id
    """)


def downgrade() -> None:
    op.execute("DROP VIEW public.recommendation_user_stats")
    op.execute("DROP VIEW public.recommendation_candidates")
