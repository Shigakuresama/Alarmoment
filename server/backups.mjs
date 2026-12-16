import { requireThat } from './clock.mjs'

export const backupActions = new Set(['backupInfo', 'readBackup', 'saveBackup', 'deleteBackup'])

function info(row) {
  return { revision: row?.revision ?? '', saved: row?.saved_at ?? 0 }
}

// One encrypted snapshot per account. The owner always comes from the authenticated session.
// Compare the revision shown to the user before replacing or deleting anything.
export async function backup(tx, user, input, now) {
  requireThat(!user.restored, 'recent_login', 403)
  requireThat(!user.restricted || input.action === 'deleteBackup' || input.action === 'backupInfo', 'restricted', 403)
  const owner = user.uid
  if (input.action === 'backupInfo') return info(await tx.one(
    'SELECT revision,saved_at FROM cloud_backups WHERE owner=$1', owner))
  const current = await tx.one(`SELECT revision,saved_at,ciphertext FROM cloud_backups
    WHERE owner=$1 FOR UPDATE`, owner)
  requireThat(input.revision === (current?.revision ?? ''), 'backup_changed', 409)
  if (input.action === 'readBackup') {
    requireThat(current, 'no_backup', 404)
    return { ...info(current), data: current.ciphertext.toString('base64') }
  }
  requireThat(input.confirm === true, 'confirm')
  if (input.action === 'deleteBackup') {
    requireThat(current, 'no_backup', 404)
    await tx.run('DELETE FROM cloud_backups WHERE owner=$1 AND revision=$2', owner, current.revision)
    return info()
  }
  requireThat(input.action === 'saveBackup' && typeof input.data === 'string' &&
    input.data.length <= 163840 && input.data.length % 4 === 0, 'backup_format')
  const bytes = Buffer.from(input.data, 'base64')
  requireThat(bytes.length >= 64 && bytes.length <= 122880 && bytes.toString('base64') === input.data &&
    bytes.subarray(0, 4).equals(Buffer.from('ALM1')), 'backup_format')
  const row = current
    ? await tx.one(`UPDATE cloud_backups SET revision=gen_random_uuid(),saved_at=$2,ciphertext=$3
        WHERE owner=$1 AND revision=$4 RETURNING revision,saved_at`, owner, now, bytes, current.revision)
    : await tx.one(`INSERT INTO cloud_backups(owner,saved_at,ciphertext) VALUES($1,$2,$3)
        ON CONFLICT DO NOTHING RETURNING revision,saved_at`, owner, now, bytes)
  requireThat(row, 'backup_changed', 409)
  return info(row)
}
